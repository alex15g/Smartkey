package com.smartkey.ical;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;
import com.smartkey.shared.error.BusinessRuleException;

@Service
public class IcalService {

    private static final Logger log = LoggerFactory.getLogger(IcalService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter UTC_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(java.time.ZoneOffset.UTC);

    private final IcalImportFeedRepository feeds;
    private final IcalUrlCipher cipher;
    private final IcalFeedClient client;
    private final IcalParser parser;
    private final CabinGateway cabins;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ApplicationEventPublisher publisher;
    private final TransactionTemplate transaction;
    private final OwnerAuditService audit;
    private final String publicBaseUrl;

    public IcalService(IcalImportFeedRepository feeds, IcalUrlCipher cipher, IcalFeedClient client,
                       IcalParser parser, CabinGateway cabins, JdbcTemplate jdbc, Clock clock,
                       ApplicationEventPublisher publisher, PlatformTransactionManager transactionManager,
                       OwnerAuditService audit,
                       @Value("${smartkey.messaging.public-base-url:http://localhost:3000}") String publicBaseUrl) {
        this.feeds = feeds;
        this.cipher = cipher;
        this.client = client;
        this.parser = parser;
        this.cabins = cabins;
        this.jdbc = jdbc;
        this.clock = clock;
        this.publisher = publisher;
        this.transaction = new TransactionTemplate(transactionManager);
        this.audit = audit;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/$", "");
    }

    @Transactional
    public IcalImportFeedView addImportFeed(UUID ownerId, UUID cabinId, String rawUrl) {
        cabins.requireOwnedBy(cabinId, ownerId);
        String normalized = client.validate(rawUrl).normalize().toASCIIString();
        UUID id = UUID.randomUUID();
        IcalUrlCipher.EncryptedUrl encrypted = cipher.encrypt(normalized, id.toString());
        try {
            feeds.insert(id, cabinId, sha256(normalized), encrypted.nonce(), encrypted.ciphertext());
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException("this calendar feed is already configured for the cabin");
        }
        audit.record(ownerId, "ICAL_IMPORT_FEED_ADDED", "ICAL_IMPORT_FEED", id, "cabin=" + cabinId);
        return new IcalImportFeedView(id, cabinId, true, null, null);
    }

    @Transactional(readOnly = true)
    public List<IcalImportFeedView> importFeeds(UUID ownerId, UUID cabinId) {
        if (cabinId != null) cabins.requireOwnedBy(cabinId, ownerId);
        return feeds.list(ownerId, cabinId);
    }

    @Transactional(readOnly = true)
    public List<IcalImportEventView> events(UUID ownerId, UUID cabinId, Instant from, Instant to,
                                            boolean includeRemoved) {
        if (cabinId != null) cabins.requireOwnedBy(cabinId, ownerId);
        return feeds.events(ownerId, cabinId, from, to, includeRemoved);
    }

    @Transactional
    public void deleteImportFeed(UUID ownerId, UUID feedId) {
        if (!feeds.isOwned(feedId, ownerId)) throw new NotFoundException("iCal feed not found");
        feeds.deleteOwned(feedId, ownerId);
        audit.record(ownerId, "ICAL_IMPORT_FEED_DELETED", "ICAL_IMPORT_FEED", feedId, "deleted");
    }

    @Transactional(readOnly = true)
    public void requireOwnedFeed(UUID ownerId, UUID feedId) {
        if (!feeds.isOwned(feedId, ownerId)) throw new NotFoundException("iCal feed not found");
    }

    public void sync(UUID feedId) {
        String errorCategory = "SYNC_FAILED";
        try {
            IcalImportFeedRepository.FeedRecord feed = feeds.find(feedId);
            String url = cipher.decrypt(feed.nonce(), feed.encryptedUrl(), feedId.toString());
            byte[] content = client.fetch(url);
            IcalImportFeedRepository.CabinRecord cabin = feeds.cabin(feed.cabinId());
            ZoneId zone = ZoneId.of(cabin.timezone());
            List<IcalEvent> events = parser.parse(content, zone);
            //the download stays outside the transaction, the stored events and their alerts commit together
            transaction.executeWithoutResult(status -> feeds.syncEvents(feed.id(), events, clock.instant())
                    .forEach(change -> publisher.publishEvent(new IcalEventAlert(cabin.ownerId(), change.eventId(),
                            change.type(), cabin.name(), LocalDate.ofInstant(change.startAt(), zone),
                            LocalDate.ofInstant(change.endAt(), zone)))));
            return;
        } catch (BusinessRuleException exception) {
            errorCategory = "INVALID_FEED";
        } catch (RuntimeException exception) {
            errorCategory = exception.getMessage() != null && exception.getMessage().startsWith("ICAL_")
                    ? exception.getMessage() : "SYNC_FAILED";
        }
        feeds.fail(feedId, errorCategory, clock.instant().plus(15, ChronoUnit.MINUTES));
        log.warn("iCal feed synchronization failed; feedId={}, category={}", feedId, errorCategory);
    }

    public List<UUID> claimDueFeeds(int limit) {
        return feeds.claimDue(limit);
    }

    @Transactional
    public IcalExportFeedView rotateExportFeed(UUID ownerId, UUID cabinId) {
        cabins.requireOwnedBy(cabinId, ownerId);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("insert into ical_export_tokens (cabin_id, token_hash, revoked_at) values (?, ?, null) "
                        + "on conflict (cabin_id) do update set token_hash = excluded.token_hash, "
                        + "created_at = now(), revoked_at = null",
                cabinId, sha256(token));
        audit.record(ownerId, "ICAL_EXPORT_TOKEN_ROTATED", "ICAL_EXPORT_FEED", cabinId, "token rotated");
        return new IcalExportFeedView(true, publicBaseUrl + "/api/public/ical/" + token + ".ics");
    }

    @Transactional(readOnly = true)
    public IcalExportFeedView exportStatus(UUID ownerId, UUID cabinId) {
        cabins.requireOwnedBy(cabinId, ownerId);
        Boolean enabled = jdbc.queryForObject("select exists (select 1 from ical_export_tokens "
                + "where cabin_id = ? and revoked_at is null)", Boolean.class, cabinId);
        return new IcalExportFeedView(Boolean.TRUE.equals(enabled), null);
    }

    @Transactional
    public void revokeExportFeed(UUID ownerId, UUID cabinId) {
        cabins.requireOwnedBy(cabinId, ownerId);
        int revoked = jdbc.update("update ical_export_tokens set revoked_at = now() where cabin_id = ? and revoked_at is null",
                cabinId);
        //a repeated revoke changes nothing, so it leaves no entry
        if (revoked > 0) {
            audit.record(ownerId, "ICAL_EXPORT_TOKEN_REVOKED", "ICAL_EXPORT_FEED", cabinId, "token revoked");
        }
    }

    @Transactional(readOnly = true)
    public String publicCalendar(String rawToken) {
        String tokenHash = sha256(rawToken);
        List<UUID> cabins = jdbc.query("select cabin_id from ical_export_tokens where token_hash = ? "
                        + "and revoked_at is null", (row, index) -> row.getObject(1, UUID.class), tokenHash);
        if (cabins.isEmpty()) throw new NotFoundException("calendar feed not found");
        UUID cabinId = cabins.getFirst();
        List<CalendarEntry> entries = new ArrayList<>();
        entries.addAll(jdbc.query("select id, check_in_at as start_at, check_out_at as end_at, 'Reserved' as title "
                        + "from reservations where cabin_id = ? and status in "
                        + "('PENDING','CONFIRMED','CHECKED_IN','OVERDUE')", this::calendarEntry, cabinId));
        entries.addAll(jdbc.query("select id, start_at, end_at, 'Unavailable' as title from calendar_blocks "
                + "where cabin_id = ?", this::calendarEntry, cabinId));
        entries.addAll(jdbc.query("select e.id, e.start_at, e.end_at, 'Unavailable' as title "
                        + "from ical_import_events e join ical_import_feeds f on f.id = e.feed_id "
                        + "where f.cabin_id = ? and f.enabled = true and e.removed_at is null", this::calendarEntry, cabinId));
        StringBuilder calendar = new StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//SmartKey//Availability//EN\r\nCALSCALE:GREGORIAN\r\n");
        for (CalendarEntry entry : entries) {
            calendar.append("BEGIN:VEVENT\r\nUID:").append(entry.id()).append("@smartkey.local\r\n")
                    .append("DTSTAMP:").append(UTC_DATE.format(clock.instant())).append("\r\n")
                    .append("DTSTART:").append(UTC_DATE.format(entry.startAt())).append("\r\n")
                    .append("DTEND:").append(UTC_DATE.format(entry.endAt())).append("\r\n")
                    .append("SUMMARY:").append(escape(entry.title())).append("\r\nEND:VEVENT\r\n");
        }
        return calendar.append("END:VCALENDAR\r\n").toString();
    }

    private CalendarEntry calendarEntry(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new CalendarEntry(row.getObject("id", UUID.class), row.getTimestamp("start_at").toInstant(),
                row.getTimestamp("end_at").toInstant(), row.getString("title"));
    }

    private String escape(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r", "").replace("\n", "\\n");
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is not available");
        }
    }

    private record CalendarEntry(UUID id, Instant startAt, Instant endAt, String title) { }
}
