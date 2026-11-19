package com.smartkey.ical;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class IcalEventLinkRepository {

    private final JdbcTemplate jdbc;

    public IcalEventLinkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    //locks the event so a sync or a second owner action waits for this one
    public Optional<LinkTarget> findOwnedForUpdate(UUID eventId, UUID ownerId) {
        return jdbc.query("select e.id, f.cabin_id, e.start_at, e.end_at, e.linked_reservation_id, e.removed_at "
                        + "from ical_import_events e join ical_import_feeds f on f.id = e.feed_id "
                        + "join cabins c on c.id = f.cabin_id join properties p on p.id = c.property_id "
                        + "where e.id = ? and p.owner_id = ? for update of e",
                (row, index) -> new LinkTarget(row.getObject("id", UUID.class), row.getObject("cabin_id", UUID.class),
                        row.getTimestamp("start_at").toInstant(), row.getTimestamp("end_at").toInstant(),
                        row.getObject("linked_reservation_id", UUID.class), row.getTimestamp("removed_at") != null),
                eventId, ownerId).stream().findFirst();
    }

    public boolean isOwned(UUID eventId, UUID ownerId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from ical_import_events e "
                + "join ical_import_feeds f on f.id = e.feed_id join cabins c on c.id = f.cabin_id "
                + "join properties p on p.id = c.property_id where e.id = ? and p.owner_id = ?)",
                Boolean.class, eventId, ownerId));
    }

    //same cabin, active, overlapping and not linked to another event; identical local dates come first
    public List<IcalLinkCandidateView> candidates(UUID eventId, UUID ownerId) {
        return jdbc.query("select r.id, r.guest_name, r.check_in_at, r.check_out_at, r.status, r.source, "
                        + "((r.check_in_at at time zone p.timezone)::date = (e.start_at at time zone p.timezone)::date "
                        + "and (r.check_out_at at time zone p.timezone)::date = (e.end_at at time zone p.timezone)::date) "
                        + "as exact_match "
                        + "from ical_import_events e join ical_import_feeds f on f.id = e.feed_id "
                        + "join cabins c on c.id = f.cabin_id join properties p on p.id = c.property_id "
                        + "join reservations r on r.cabin_id = f.cabin_id "
                        + "where e.id = ? and p.owner_id = ? and r.status in (" + IcalImportFeedRepository.BLOCKING_STATUSES
                        + ") and r.check_in_at < e.end_at and r.check_out_at > e.start_at "
                        + "and not exists (select 1 from ical_import_events o where o.linked_reservation_id = r.id "
                        + "and o.id <> e.id) order by exact_match desc, r.check_in_at",
                (row, index) -> new IcalLinkCandidateView(row.getObject("id", UUID.class), row.getString("guest_name"),
                        row.getTimestamp("check_in_at").toInstant(), row.getTimestamp("check_out_at").toInstant(),
                        row.getString("status"), row.getString("source"), row.getBoolean("exact_match")),
                eventId, ownerId);
    }

    public boolean isLinkedToAnotherEvent(UUID reservationId, UUID eventId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from ical_import_events "
                + "where linked_reservation_id = ? and id <> ?)", Boolean.class, reservationId, eventId));
    }

    //the current event dates become the reference for detecting a later date change
    public void link(UUID eventId, UUID reservationId, Instant now) {
        jdbc.update("update ical_import_events set linked_reservation_id = ?, linked_start_at = start_at, "
                + "linked_end_at = end_at, linked_at = ? where id = ?", reservationId, Timestamp.from(now), eventId);
    }

    public void unlink(UUID eventId) {
        jdbc.update("update ical_import_events set linked_reservation_id = null, linked_start_at = null, "
                + "linked_end_at = null, linked_at = null where id = ?", eventId);
    }

    public void delete(UUID eventId) {
        jdbc.update("delete from ical_import_events where id = ?", eventId);
    }

    public record LinkTarget(UUID id, UUID cabinId, Instant startAt, Instant endAt,
                             UUID linkedReservationId, boolean removed) {

        boolean overlaps(Instant checkIn, Instant checkOut) {
            return checkIn.isBefore(endAt) && checkOut.isAfter(startAt);
        }
    }
}
