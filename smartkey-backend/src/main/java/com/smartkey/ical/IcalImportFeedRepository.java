package com.smartkey.ical;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class IcalImportFeedRepository {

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

    public ZoneRecord cabinZone(UUID cabinId) {
        return jdbc.queryForObject("select p.timezone from cabins c join properties p on p.id = c.property_id "
                        + "where c.id = ?", (row, index) -> new ZoneRecord(row.getString(1)), cabinId);
    }

    public List<IcalImportEventView> events(UUID ownerId, UUID cabinId, Instant from, Instant to) {
        String filter = cabinId == null ? "" : "and f.cabin_id = ? ";
        String sql = "select e.id, f.cabin_id, e.start_at, e.end_at, e.summary, e.conflicted "
                + "from ical_import_events e join ical_import_feeds f on f.id = e.feed_id "
                + "join cabins c on c.id = f.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? " + filter + "and e.start_at < ? and e.end_at > ? "
                + "order by e.start_at";
        if (cabinId == null) return jdbc.query(sql, this::toEvent, ownerId, Timestamp.from(to), Timestamp.from(from));
        return jdbc.query(sql, this::toEvent, ownerId, cabinId, Timestamp.from(to), Timestamp.from(from));
    }

    @Transactional
    public void replaceEvents(UUID feedId, UUID cabinId, List<IcalEvent> events, Instant now) {
        jdbc.update("delete from ical_import_events where feed_id = ?", feedId);
        Set<String> seenUids = new HashSet<>();
        for (IcalEvent event : events) {
            //a repeated uid (recurrence override) keeps the first occurrence instead of failing the whole feed
            if (!seenUids.add(event.uid())) {
                continue;
            }
            Boolean conflict = jdbc.queryForObject("select exists (select 1 from reservations where cabin_id = ? "
                            + "and status in ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'OVERDUE') "
                            + "and check_in_at < ? and check_out_at > ?) or exists "
                            + "(select 1 from calendar_blocks where cabin_id = ? and start_at < ? and end_at > ?) or exists "
                            + "(select 1 from calendar_reservation_holds where cabin_id = ? and expires_at > now() "
                            + "and start_at < ? and end_at > ?)",
                    Boolean.class, cabinId, Timestamp.from(event.endAt()), Timestamp.from(event.startAt()),
                    cabinId, Timestamp.from(event.endAt()), Timestamp.from(event.startAt()),
                    cabinId, Timestamp.from(event.endAt()), Timestamp.from(event.startAt()));
            jdbc.update("insert into ical_import_events (id, feed_id, external_uid, start_at, end_at, summary, "
                            + "conflicted, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), feedId, event.uid(), Timestamp.from(event.startAt()), Timestamp.from(event.endAt()),
                    event.summary(), Boolean.TRUE.equals(conflict), Timestamp.from(now));
        }
        jdbc.update("update ical_import_feeds set last_synced_at = ?, next_sync_at = ?, lease_until = null, "
                        + "last_error_category = null where id = ?", Timestamp.from(now),
                Timestamp.from(now.plusSeconds(3 * 60 * 60)), feedId);
    }

    public void fail(UUID feedId, String category, Instant retryAt) {
        jdbc.update("update ical_import_feeds set last_error_category = ?, next_sync_at = ?, lease_until = null "
                + "where id = ?", category, Timestamp.from(retryAt), feedId);
    }

    private IcalImportFeedView toFeed(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        Timestamp syncedAt = row.getTimestamp("last_synced_at");
        return new IcalImportFeedView(row.getObject("id", UUID.class), row.getObject("cabin_id", UUID.class),
                row.getBoolean("enabled"), syncedAt == null ? null : syncedAt.toInstant(),
                row.getString("last_error_category"));
    }

    private IcalImportEventView toEvent(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new IcalImportEventView(row.getObject("id", UUID.class), row.getObject("cabin_id", UUID.class),
                row.getTimestamp("start_at").toInstant(), row.getTimestamp("end_at").toInstant(),
                row.getString("summary"), row.getBoolean("conflicted"));
    }

    public record FeedRecord(UUID id, UUID cabinId, byte[] nonce, byte[] encryptedUrl) { }
    public record ZoneRecord(String timezone) { }
}
