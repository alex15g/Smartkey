package com.smartkey.calendar;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.smartkey.reservation.domain.ReservationStatus;

@Repository
public class CalendarBlockRepository {

    private static final String BLOCKING_STATUSES = ReservationStatus.blocking().stream()
            .map(status -> "'" + status.name() + "'")
            .collect(Collectors.joining(","));
    private final JdbcTemplate jdbc;

    public CalendarBlockRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean hasConflict(UUID cabinId, Instant from, Instant to) {
        return hasConflict(cabinId, "", "", List.of(), from, to);
    }

    //the reservation itself and the imported event linked to it do not block its own dates
    public boolean hasConflictExcept(UUID cabinId, UUID reservationId, Instant from, Instant to) {
        return hasConflict(cabinId, "and r.id <> ?", "and e.linked_reservation_id is distinct from ?",
                List.of(reservationId, reservationId), from, to);
    }

    public boolean hasConflictIgnoringIcalEvent(UUID cabinId, UUID icalEventId, Instant from, Instant to) {
        return hasConflict(cabinId, "", "and e.id <> ?", List.of(icalEventId), from, to);
    }

    private boolean hasConflict(UUID cabinId, String reservationFilter, String eventFilter, List<Object> filterArgs,
                                Instant from, Instant to) {
        String sql = "with unavailable_periods as (" + unavailablePeriodsQuery(reservationFilter, eventFilter)
                + ") select exists (select 1 from unavailable_periods where cabin_id = ? "
                + "and start_at < ? and end_at > ?)";
        List<Object> args = new ArrayList<>(filterArgs);
        args.add(cabinId);
        args.add(Timestamp.from(to));
        args.add(Timestamp.from(from));
        return Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, args.toArray()));
    }

    public List<UUID> findAvailablePublicCabinIds(String slug, Instant checkIn, Instant checkOut, int guests) {
        String sql = "with unavailable_periods as (" + unavailablePeriodsQuery("", "") + ") "
                + "select c.id from cabins c join properties p on p.id = c.property_id "
                + "where p.slug = ? and p.public_visible = true and c.active = true and c.capacity >= ? "
                + "and not exists (select 1 from unavailable_periods u where u.cabin_id = c.id "
                + "and u.start_at < ? and u.end_at > ?) order by c.created_at desc";
        return jdbc.query(sql, (row, index) -> row.getObject("id", UUID.class),
                slug, guests, Timestamp.from(checkOut), Timestamp.from(checkIn));
    }

    public List<AvailabilityPeriod> findUnavailablePeriods(UUID cabinId, Instant from, Instant to) {
        String sql = "with unavailable_periods as (" + unavailablePeriodsQuery("", "") + ") "
                + "select greatest(u.start_at, ?) as start_at, least(u.end_at, ?) as end_at "
                + "from unavailable_periods u where u.cabin_id = ? and u.start_at < ? and u.end_at > ? "
                + "order by start_at, end_at";
        var timestampFrom = Timestamp.from(from);
        var timestampTo = Timestamp.from(to);
        return jdbc.query(sql, (row, index) -> new AvailabilityPeriod(
                        row.getTimestamp("start_at").toInstant(), row.getTimestamp("end_at").toInstant()),
                timestampFrom, timestampTo, cabinId, timestampTo, timestampFrom);
    }

    //an imported event that left the feed no longer blocks, a linked one still does
    private String unavailablePeriodsQuery(String reservationFilter, String eventFilter) {
        return """
                select r.cabin_id, r.check_in_at as start_at, r.check_out_at as end_at
                from reservations r where r.status in (%s) %s
                union all
                select b.cabin_id, b.start_at, b.end_at from calendar_blocks b
                union all
                select f.cabin_id, e.start_at, e.end_at from ical_import_events e
                join ical_import_feeds f on f.id = e.feed_id where f.enabled = true and e.removed_at is null %s
                union all
                select h.cabin_id, h.start_at, h.end_at from calendar_reservation_holds h
                where h.expires_at > now()
                """.formatted(BLOCKING_STATUSES, reservationFilter, eventFilter);
    }

    public CalendarBlockView create(UUID cabinId, UUID ownerId, Instant from, Instant to, String reason) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into calendar_blocks (id, cabin_id, start_at, end_at, reason, created_by) "
                        + "values (?, ?, ?, ?, ?, ?)", id, cabinId, Timestamp.from(from), Timestamp.from(to), reason, ownerId);
        return new CalendarBlockView(id, cabinId, from, to, reason);
    }

    public List<CalendarBlockView> findOwned(UUID ownerId, UUID cabinId, Instant from, Instant to) {
        String cabinFilter = cabinId == null ? "" : "and b.cabin_id = ? ";
        String sql = "select b.id, b.cabin_id, b.start_at, b.end_at, b.reason from calendar_blocks b "
                        + "join cabins c on c.id = b.cabin_id join properties p on p.id = c.property_id "
                        + "where p.owner_id = ? " + cabinFilter
                        + "and b.start_at < ? and b.end_at > ? order by b.start_at";
        if (cabinId == null) {
            return jdbc.query(sql,
                (row, index) -> new CalendarBlockView(row.getObject("id", UUID.class),
                        row.getObject("cabin_id", UUID.class), row.getTimestamp("start_at").toInstant(),
                        row.getTimestamp("end_at").toInstant(), row.getString("reason")),
                ownerId, Timestamp.from(to), Timestamp.from(from));
        }
        return jdbc.query(sql,
                (row, index) -> new CalendarBlockView(row.getObject("id", UUID.class),
                        row.getObject("cabin_id", UUID.class), row.getTimestamp("start_at").toInstant(),
                        row.getTimestamp("end_at").toInstant(), row.getString("reason")),
                ownerId, cabinId, Timestamp.from(to), Timestamp.from(from));
    }

    public boolean deleteOwned(UUID ownerId, UUID cabinId, UUID blockId) {
        return jdbc.update("delete from calendar_blocks b using cabins c, properties p "
                + "where b.id = ? and b.cabin_id = ? and c.id = b.cabin_id and p.id = c.property_id "
                + "and p.owner_id = ?", blockId, cabinId, ownerId) == 1;
    }
}
