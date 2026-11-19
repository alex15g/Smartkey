package com.smartkey.reservation.domain;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StayTimeRequestRepository {

    private static final String COLUMNS = "id, reservation_id, kind, requested_at, original_at, guest_note, "
            + "status, decision_reason, created_at, decided_at";

    //a request joined with the data the owner needs to decide
    public record OwnerRow(StayTimeRequest request, UUID cabinId, String cabinName, String guestName,
                           Instant checkIn, Instant checkOut) {
    }

    private final JdbcTemplate jdbc;

    public StayTimeRequestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(StayTimeRequest request) {
        jdbc.update("insert into stay_time_requests (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                request.id(), request.reservationId(), request.kind().name(), Timestamp.from(request.requestedAt()),
                Timestamp.from(request.originalAt()), request.guestNote(), request.status().name(),
                request.decisionReason(), Timestamp.from(request.createdAt()), null);
    }

    public List<StayTimeRequest> findByReservation(UUID reservationId) {
        return jdbc.query("select " + COLUMNS + " from stay_time_requests where reservation_id = ? "
                + "order by created_at desc, id desc", (rs, row) -> map(rs), reservationId);
    }

    //the cabin lock is taken first by the caller, then this row is locked
    public Optional<StayTimeRequest> findByIdForUpdate(UUID id) {
        return jdbc.query("select " + COLUMNS + " from stay_time_requests where id = ? for update",
                (rs, row) -> map(rs), id).stream().findFirst();
    }

    //a request of another owner is reported as missing
    public Optional<OwnerRow> findOwned(UUID id, UUID ownerId) {
        return jdbc.query(ownerSql("where p.owner_id = ? and s.id = ?"), (rs, row) -> mapOwner(rs), ownerId, id)
                .stream().findFirst();
    }

    public List<OwnerRow> listOwned(UUID ownerId, StayTimeRequestStatus status, int limit) {
        if (status == null) {
            return jdbc.query(ownerSql("where p.owner_id = ?") + " order by s.created_at desc, s.id desc limit ?",
                    (rs, row) -> mapOwner(rs), ownerId, limit);
        }
        return jdbc.query(ownerSql("where p.owner_id = ? and s.status = ?")
                + " order by s.created_at desc, s.id desc limit ?", (rs, row) -> mapOwner(rs),
                ownerId, status.name(), limit);
    }

    public void markDecided(UUID id, StayTimeRequestStatus status, String reason, Instant now) {
        jdbc.update("update stay_time_requests set status = ?, decision_reason = ?, decided_at = ? "
                + "where id = ? and status = 'PENDING'", status.name(), reason, Timestamp.from(now), id);
    }

    public int rejectPending(UUID reservationId, String reason, Instant now) {
        return jdbc.update("update stay_time_requests set status = 'REJECTED', decision_reason = ?, decided_at = ? "
                + "where reservation_id = ? and status = 'PENDING'", reason, Timestamp.from(now), reservationId);
    }

    public int rejectPendingOfKind(UUID reservationId, StayTimeKind kind, String reason, Instant now) {
        return jdbc.update("update stay_time_requests set status = 'REJECTED', decision_reason = ?, decided_at = ? "
                + "where reservation_id = ? and kind = ? and status = 'PENDING'", reason, Timestamp.from(now),
                reservationId, kind.name());
    }

    public String timezoneOf(UUID reservationId) {
        return jdbc.queryForObject("select p.timezone from reservations r join cabins c on c.id = r.cabin_id "
                + "join properties p on p.id = c.property_id where r.id = ?", String.class, reservationId);
    }

    //start of the nearest active stay of the cabin that begins at or after the given instant
    public Optional<Instant> nextStayStart(UUID cabinId, UUID reservationId, Instant after) {
        Timestamp start = jdbc.queryForObject("select min(check_in_at) from reservations where cabin_id = ? "
                + "and id <> ? and status in ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'OVERDUE') "
                + "and check_in_at >= ?", Timestamp.class, cabinId, reservationId, Timestamp.from(after));
        return Optional.ofNullable(instant(start));
    }

    //end of the nearest active stay of the cabin that ends at or before the given instant
    public Optional<Instant> previousStayEnd(UUID cabinId, UUID reservationId, Instant before) {
        Timestamp end = jdbc.queryForObject("select max(check_out_at) from reservations where cabin_id = ? "
                + "and id <> ? and status in ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'OVERDUE') "
                + "and check_out_at <= ?", Timestamp.class, cabinId, reservationId, Timestamp.from(before));
        return Optional.ofNullable(instant(end));
    }

    private static String ownerSql(String where) {
        return "select s.id, s.reservation_id, s.kind, s.requested_at, s.original_at, s.guest_note, s.status, "
                + "s.decision_reason, s.created_at, s.decided_at, r.cabin_id, c.name as cabin_name, "
                + "r.guest_name, r.check_in_at, r.check_out_at "
                + "from stay_time_requests s join reservations r on r.id = s.reservation_id "
                + "join cabins c on c.id = r.cabin_id join properties p on p.id = c.property_id " + where;
    }

    private static OwnerRow mapOwner(ResultSet rs) throws SQLException {
        return new OwnerRow(map(rs), rs.getObject("cabin_id", UUID.class), rs.getString("cabin_name"),
                rs.getString("guest_name"), rs.getTimestamp("check_in_at").toInstant(),
                rs.getTimestamp("check_out_at").toInstant());
    }

    private static StayTimeRequest map(ResultSet rs) throws SQLException {
        return new StayTimeRequest(rs.getObject("id", UUID.class), rs.getObject("reservation_id", UUID.class),
                StayTimeKind.valueOf(rs.getString("kind")), rs.getTimestamp("requested_at").toInstant(),
                rs.getTimestamp("original_at").toInstant(), rs.getString("guest_note"),
                StayTimeRequestStatus.valueOf(rs.getString("status")), rs.getString("decision_reason"),
                rs.getTimestamp("created_at").toInstant(), instant(rs.getTimestamp("decided_at")));
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
