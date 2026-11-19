package com.smartkey.ical;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.reservation.domain.ReservationStatus;

@Repository
public class IcalImportFeedRepository {

    static final String BLOCKING_STATUSES = ReservationStatus.blocking().stream()
            .map(status -> "'" + status.name() + "'")
            .collect(Collectors.joining(","));
    private static final String EVENT_VIEW = "select e.id, f.cabin_id, e.start_at, e.end_at, e.summary, e.conflicted, "
            + "e.linked_reservation_id, e.linked_start_at, e.linked_end_at, e.removed_at, "
            + "r.guest_name as linked_guest_name "
            + "from ical_import_events e join ical_import_feeds f on f.id = e.feed_id "
            + "join cabins c on c.id = f.cabin_id join properties p on p.id = c.property_id "
            + "left join reservations r on r.id = e.linked_reservation_id ";

    private final JdbcTemplate jdbc;

    public IcalImportFeedRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, UUID cabinId, String fingerprint, byte[] nonce, byte[] encryptedUrl) {
        jdbc.update("insert into ical_import_feeds (id, cabin_id, feed_url_fingerprint, encryption_nonce, "
                        + "encrypted_feed_url) values (?, ?, ?, ?, ?)",
                id, cabinId, fingerprint, nonce, encryptedUrl);
    }

    public List<IcalImportFeedView> list(UUID ownerId, UUID cabinId) {
        String filter = cabinId == null ? "" : "and f.cabin_id = ? ";
        String sql = "select f.id, f.cabin_id, f.enabled, f.last_synced_at, f.last_error_category "
                + "from ical_import_feeds f join cabins c on c.id = f.cabin_id "
                + "join properties p on p.id = c.property_id where p.owner_id = ? " + filter + "order by f.created_at";
        if (cabinId == null) return jdbc.query(sql, this::toFeed, ownerId);
        return jdbc.query(sql, this::toFeed, ownerId, cabinId);
    }

    public FeedRecord find(UUID feedId) {
        return jdbc.queryForObject("select id, cabin_id, encryption_nonce, encrypted_feed_url "
                        + "from ical_import_feeds where id = ? and enabled = true",
                (row, index) -> new FeedRecord(row.getObject("id", UUID.class), row.getObject("cabin_id", UUID.class),
                        row.getBytes("encryption_nonce"), row.getBytes("encrypted_feed_url")), feedId);
    }

    public boolean isOwned(UUID feedId, UUID ownerId) {
        Boolean value = jdbc.queryForObject("select exists (select 1 from ical_import_feeds f "
                + "join cabins c on c.id = f.cabin_id join properties p on p.id = c.property_id "
                + "where f.id = ? and p.owner_id = ?)", Boolean.class, feedId, ownerId);
        return Boolean.TRUE.equals(value);
    }

    public void deleteOwned(UUID feedId, UUID ownerId) {
        jdbc.update("delete from ical_import_feeds f using cabins c, properties p "
                + "where f.id = ? and c.id = f.cabin_id and p.id = c.property_id and p.owner_id = ?", feedId, ownerId);
    }

    public List<UUID> claimDue(int limit) {
        return jdbc.query("with due as (select id from ical_import_feeds where enabled = true "
                        + "and next_sync_at <= now() and (lease_until is null or lease_until < now()) "
                        + "order by next_sync_at, id for update skip locked limit ?) "
                        + "update ical_import_feeds f set lease_until = now() + interval '2 minutes' "
                        + "from due where f.id = due.id returning f.id",
                (row, index) -> row.getObject(1, UUID.class), limit);
    }

    public CabinRecord cabin(UUID cabinId) {
        return jdbc.queryForObject("select p.owner_id, c.name, p.timezone from cabins c "
                        + "join properties p on p.id = c.property_id where c.id = ?",
                (row, index) -> new CabinRecord(row.getObject("owner_id", UUID.class), row.getString("name"),
                        row.getString("timezone")), cabinId);
    }

    public List<IcalImportEventView> events(UUID ownerId, UUID cabinId, Instant from, Instant to, boolean includeRemoved) {
        String filter = (cabinId == null ? "" : "and f.cabin_id = ? ") + (includeRemoved ? "" : "and e.removed_at is null ");
        String sql = EVENT_VIEW + "where p.owner_id = ? " + filter + "and e.start_at < ? and e.end_at > ? "
                + "order by e.start_at";
        if (cabinId == null) return jdbc.query(sql, this::toEvent, ownerId, Timestamp.from(to), Timestamp.from(from));
        return jdbc.query(sql, this::toEvent, ownerId, cabinId, Timestamp.from(to), Timestamp.from(from));
    }

    public Optional<IcalImportEventView> findView(UUID eventId) {
        return jdbc.query(EVENT_VIEW + "where e.id = ?", this::toEvent, eventId).stream().findFirst();
    }

    //events keep their id across syncs (matched by uid), so links and notifications stay attached
    @Transactional
    public List<SyncChange> syncEvents(UUID feedId, List<IcalEvent> events, Instant now) {
        Map<String, UUID> previous = jdbc.query("select id, external_uid from ical_import_events where feed_id = ?",
                        (row, index) -> Map.entry(row.getString("external_uid"), row.getObject("id", UUID.class)), feedId)
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        List<SyncChange> changes = new ArrayList<>();
        Set<String> seenUids = new HashSet<>();
        for (IcalEvent event : events) {
            //a repeated uid (recurrence override) keeps the first occurrence instead of failing the whole feed
            if (!seenUids.add(event.uid())) {
                continue;
            }
            StoredEvent stored = upsert(feedId, event, now);
            if (refreshConflict(stored.id())) {
                changes.add(new SyncChange(stored.id(), IcalEventAlert.Type.CONFLICT, event.startAt(), event.endAt()));
            }
            if (stored.linkedReservationId() != null && (!event.startAt().equals(stored.linkedStartAt())
                    || !event.endAt().equals(stored.linkedEndAt()))) {
                changes.add(new SyncChange(stored.id(), IcalEventAlert.Type.DATES_CHANGED, event.startAt(), event.endAt()));
            }
        }
        for (Map.Entry<String, UUID> old : previous.entrySet()) {
            if (!seenUids.contains(old.getKey())) {
                markGone(old.getValue(), now).ifPresent(changes::add);
            }
        }
        jdbc.update("update ical_import_feeds set last_synced_at = ?, next_sync_at = ?, lease_until = null, "
                        + "last_error_category = null where id = ?", Timestamp.from(now),
                Timestamp.from(now.plusSeconds(3 * 60 * 60)), feedId);
        return changes;
    }

    private StoredEvent upsert(UUID feedId, IcalEvent event, Instant now) {
        return jdbc.queryForObject("insert into ical_import_events (id, feed_id, external_uid, start_at, end_at, summary, "
                        + "updated_at) values (?, ?, ?, ?, ?, ?, ?) on conflict (feed_id, external_uid) do update set "
                        + "start_at = excluded.start_at, end_at = excluded.end_at, summary = excluded.summary, "
                        + "removed_at = null, updated_at = excluded.updated_at "
                        + "returning id, linked_reservation_id, linked_start_at, linked_end_at",
                (row, index) -> new StoredEvent(row.getObject("id", UUID.class),
                        row.getObject("linked_reservation_id", UUID.class),
                        instant(row, "linked_start_at"), instant(row, "linked_end_at")),
                UUID.randomUUID(), feedId, event.uid(), Timestamp.from(event.startAt()), Timestamp.from(event.endAt()),
                event.summary(), Timestamp.from(now));
    }

    //an unlinked event leaves with the feed, a linked one stays so the owner sees what happened to the booking
    private Optional<SyncChange> markGone(UUID eventId, Instant now) {
        if (jdbc.update("delete from ical_import_events where id = ? and linked_reservation_id is null", eventId) == 1) {
            return Optional.empty();
        }
        return jdbc.query("update ical_import_events set removed_at = ?, conflicted = false "
                        + "where id = ? and removed_at is null returning start_at, end_at",
                (row, index) -> new SyncChange(eventId, IcalEventAlert.Type.REMOVED,
                        row.getTimestamp("start_at").toInstant(), row.getTimestamp("end_at").toInstant()),
                Timestamp.from(now), eventId).stream().findFirst();
    }

    //a conflict is an overlap with anything except the reservation the owner linked to this event
    public boolean refreshConflict(UUID eventId) {
        Boolean conflicted = jdbc.queryForObject("update ical_import_events e set conflicted = e.removed_at is null and ("
                        + "exists (select 1 from reservations r where r.cabin_id = f.cabin_id "
                        + "and r.status in (" + BLOCKING_STATUSES + ") and r.id is distinct from e.linked_reservation_id "
                        + "and r.check_in_at < e.end_at and r.check_out_at > e.start_at) "
                        + "or exists (select 1 from calendar_blocks b where b.cabin_id = f.cabin_id "
                        + "and b.start_at < e.end_at and b.end_at > e.start_at) "
                        + "or exists (select 1 from calendar_reservation_holds h where h.cabin_id = f.cabin_id "
                        + "and h.expires_at > now() and h.start_at < e.end_at and h.end_at > e.start_at)) "
                        + "from ical_import_feeds f where f.id = e.feed_id and e.id = ? returning e.conflicted",
                Boolean.class, eventId);
        return Boolean.TRUE.equals(conflicted);
    }

    public void fail(UUID feedId, String category, Instant retryAt) {
        jdbc.update("update ical_import_feeds set last_error_category = ?, next_sync_at = ?, lease_until = null "
                + "where id = ?", category, Timestamp.from(retryAt), feedId);
    }

    private IcalImportFeedView toFeed(ResultSet row, int index) throws SQLException {
        Timestamp syncedAt = row.getTimestamp("last_synced_at");
        return new IcalImportFeedView(row.getObject("id", UUID.class), row.getObject("cabin_id", UUID.class),
                row.getBoolean("enabled"), syncedAt == null ? null : syncedAt.toInstant(),
                row.getString("last_error_category"));
    }

    private IcalImportEventView toEvent(ResultSet row, int index) throws SQLException {
        Instant startAt = row.getTimestamp("start_at").toInstant();
        Instant endAt = row.getTimestamp("end_at").toInstant();
        boolean conflicted = row.getBoolean("conflicted");
        UUID linkedReservationId = row.getObject("linked_reservation_id", UUID.class);
        Instant removedAt = instant(row, "removed_at");
        IcalEventState state = IcalEventState.of(conflicted, linkedReservationId, startAt, endAt,
                instant(row, "linked_start_at"), instant(row, "linked_end_at"), removedAt);
        return new IcalImportEventView(row.getObject("id", UUID.class), row.getObject("cabin_id", UUID.class),
                startAt, endAt, row.getString("summary"), conflicted, state, linkedReservationId,
                row.getString("linked_guest_name"), removedAt);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    public record FeedRecord(UUID id, UUID cabinId, byte[] nonce, byte[] encryptedUrl) { }
    public record CabinRecord(UUID ownerId, String name, String timezone) { }
    public record SyncChange(UUID eventId, IcalEventAlert.Type type, Instant startAt, Instant endAt) { }
    private record StoredEvent(UUID id, UUID linkedReservationId, Instant linkedStartAt, Instant linkedEndAt) { }
}
