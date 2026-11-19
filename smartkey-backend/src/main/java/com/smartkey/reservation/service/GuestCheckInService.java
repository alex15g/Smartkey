package com.smartkey.reservation.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.NotFoundException;

//the online check-in of a guest: arrival time, optional vehicle plate and the acceptance of the house rules
@Service
public class GuestCheckInService {

    public record GuestCheckIn(LocalTime estimatedArrivalTime, String vehiclePlate, Instant completedAt) { }

    private final JdbcTemplate jdbc;

    public GuestCheckInService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public GuestCheckIn find(UUID reservationId) {
        return jdbc.query("select estimated_arrival_time, vehicle_plate, completed_at from reservation_checkins "
                + "where reservation_id = ?", (rs, row) -> new GuestCheckIn(rs.getTime("estimated_arrival_time")
                .toLocalTime(), rs.getString("vehicle_plate"), rs.getTimestamp("completed_at").toInstant()),
                reservationId).stream().findFirst().orElse(null);
    }

    //the caller checked the link and the reservation state, a second submit updates the same row
    @Transactional
    public GuestCheckIn submit(UUID reservationId, LocalTime arrival, String vehiclePlate, Instant now) {
        Timestamp stamp = Timestamp.from(now);
        jdbc.update("insert into reservation_checkins(reservation_id, estimated_arrival_time, vehicle_plate, "
                + "rules_accepted_at, completed_at, updated_at) values (?,?,?,?,?,?) "
                + "on conflict (reservation_id) do update set estimated_arrival_time = excluded.estimated_arrival_time, "
                + "vehicle_plate = excluded.vehicle_plate, rules_accepted_at = excluded.updated_at, "
                + "updated_at = excluded.updated_at", reservationId, arrival, normalizePlate(vehiclePlate), stamp,
                stamp, stamp);
        return find(reservationId);
    }

    //a reservation of another owner is a 404, a reservation without check-in gives null
    @Transactional(readOnly = true)
    public GuestCheckIn findForOwner(UUID ownerId, UUID reservationId) {
        Integer owned = jdbc.queryForObject("select count(*) from reservations r join cabins c on c.id = r.cabin_id "
                + "join properties p on p.id = c.property_id where r.id = ? and p.owner_id = ?", Integer.class,
                reservationId, ownerId);
        if (owned == null || owned == 0) throw new NotFoundException("reservation not found");
        return find(reservationId);
    }

    private static String normalizePlate(String plate) {
        if (plate == null || plate.isBlank()) return null;
        return plate.trim().toUpperCase(Locale.ROOT);
    }
}
