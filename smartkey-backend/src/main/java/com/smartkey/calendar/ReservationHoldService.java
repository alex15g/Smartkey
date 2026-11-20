package com.smartkey.calendar;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class ReservationHoldService {

    private static final Duration DEFAULT_LIFETIME = Duration.ofHours(24);
    private static final Duration MAX_LIFETIME = Duration.ofHours(24);

    private final JdbcTemplate jdbc;
    private final CabinGateway cabins;
    private final CalendarBlockRepository calendar;
    private final OwnerAuditService audit;
    private final Clock clock;

    public ReservationHoldService(JdbcTemplate jdbc, CabinGateway cabins, CalendarBlockRepository calendar,
                                  OwnerAuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.cabins = cabins;
        this.calendar = calendar;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public ReservationHoldView create(UUID ownerId, ReservationHoldRequest request) {
        Instant now = clock.instant();
        if (!request.startAt().isBefore(request.endAt()) || request.startAt().isBefore(now)) {
            throw new ConflictException("hold period must be valid and begin now or later");
        }
        Instant expiresAt = request.expiresAt() == null ? now.plus(DEFAULT_LIFETIME) : request.expiresAt();
        Duration lifetime = Duration.between(now, expiresAt);
        if (lifetime.isNegative() || lifetime.isZero() || lifetime.compareTo(MAX_LIFETIME) > 0) {
            throw new ConflictException("hold expiry must be within 24 hours");
        }
        cabins.requireActiveForBooking(request.cabinId(), ownerId);
        if (calendar.hasConflict(request.cabinId(), request.startAt(), request.endAt())) {
            throw new ConflictException("the selected period is already occupied or held");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into calendar_reservation_holds(id,cabin_id,created_by,start_at,end_at,expires_at,reason) "
                        + "values (?,?,?,?,?,?,?)", id, request.cabinId(), ownerId, Timestamp.from(request.startAt()),
                Timestamp.from(request.endAt()), Timestamp.from(expiresAt), request.reason().trim());
        audit.record(ownerId, "CALENDAR_HOLD_CREATED", "CALENDAR_HOLD", id,
                request.cabinId() + "; expires=" + expiresAt);
        return new ReservationHoldView(id, request.cabinId(), request.startAt(), request.endAt(), expiresAt,
                request.reason().trim());
    }

    @Transactional(readOnly = true)
    public List<ReservationHoldView> list(UUID ownerId, UUID cabinId, Instant from, Instant to) {
        if (!from.isBefore(to)) throw new ConflictException("from must be before to");
        if (cabinId != null) cabins.requireOwnedBy(cabinId, ownerId);
        String cabinFilter = cabinId == null ? "" : "and h.cabin_id=? ";
        String sql = "select h.id,h.cabin_id,h.start_at,h.end_at,h.expires_at,h.reason from calendar_reservation_holds h "
                + "join cabins c on c.id=h.cabin_id join properties p on p.id=c.property_id "
                + "where p.owner_id=? and h.expires_at>? " + cabinFilter
                + "and h.start_at<? and h.end_at>? order by h.start_at,h.id";
        var mapper = (org.springframework.jdbc.core.RowMapper<ReservationHoldView>) (row, index) ->
                new ReservationHoldView(row.getObject("id", UUID.class), row.getObject("cabin_id", UUID.class),
                        row.getTimestamp("start_at").toInstant(), row.getTimestamp("end_at").toInstant(),
                        row.getTimestamp("expires_at").toInstant(), row.getString("reason"));
        if (cabinId == null) return jdbc.query(sql, mapper, ownerId, Timestamp.from(clock.instant()),
                Timestamp.from(to), Timestamp.from(from));
        return jdbc.query(sql, mapper, ownerId, Timestamp.from(clock.instant()), cabinId,
                Timestamp.from(to), Timestamp.from(from));
    }

    //expired holds no longer block anything, the rows are only dead weight
    @Transactional
    public int purgeExpired() {
        return jdbc.update("delete from calendar_reservation_holds where expires_at <= ?",
                Timestamp.from(clock.instant()));
    }

    @Transactional
    public void delete(UUID ownerId, UUID holdId) {
        int changed = jdbc.update("delete from calendar_reservation_holds h using cabins c,properties p "
                + "where h.id=? and c.id=h.cabin_id and p.id=c.property_id and p.owner_id=?", holdId, ownerId);
        if (changed == 0) throw new NotFoundException("calendar hold not found");
        audit.record(ownerId, "CALENDAR_HOLD_RELEASED", "CALENDAR_HOLD", holdId, null);
    }
}
