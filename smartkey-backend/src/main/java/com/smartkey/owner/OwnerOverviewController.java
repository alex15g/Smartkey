package com.smartkey.owner;

import java.time.Clock;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.payment.PaymentsDueService;

@RestController
@RequestMapping("/api/owner/dashboard")
public class OwnerOverviewController {

    private final JdbcTemplate jdbc;
    private final PaymentsDueService payments;
    private final Clock clock;

    public OwnerOverviewController(JdbcTemplate jdbc, PaymentsDueService payments, Clock clock) {
        this.jdbc = jdbc;
        this.payments = payments;
        this.clock = clock;
    }

    @GetMapping
    public Map<String, Object> dashboard(@RequestParam Instant from, @RequestParam Instant to,
                                         @AuthenticationPrincipal Jwt jwt) {
        UUID ownerId = UUID.fromString(jwt.getSubject());
        Map<String, Object> counts = jdbc.queryForMap("select "
                + "count(*) filter (where r.status = 'PENDING') as pending, "
                + "count(*) filter (where r.status = 'CONFIRMED' and r.check_in_at >= ? and r.check_in_at < ?) as arrivals, "
                + "count(*) filter (where r.status in ('CONFIRMED','CHECKED_IN') and r.check_out_at >= ? and r.check_out_at < ?) as departures, "
                + "count(*) filter (where r.status = 'CHECKED_IN') as checked_in, "
                + "count(*) filter (where r.status = 'OVERDUE') as overdue "
                + "from reservations r join cabins c on c.id = r.cabin_id "
                + "join properties p on p.id = c.property_id where p.owner_id = ?",
                Timestamp.from(from), Timestamp.from(to), Timestamp.from(from), Timestamp.from(to), ownerId);
        List<Map<String, Object>> recent = jdbc.queryForList("select r.id, r.cabin_id as \"cabinId\", c.name as \"cabinName\", "
                + "r.guest_name as \"guestName\", r.guest_count as \"guestCount\", r.check_in_at as \"checkIn\", "
                + "r.check_out_at as \"checkOut\", r.status, r.source, r.total_price as \"totalPrice\", r.price_currency as currency "
                + "from reservations r join cabins c on c.id = r.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and r.check_out_at >= ? order by r.check_in_at limit 12",
                ownerId, Timestamp.from(from));
        Integer cabins = jdbc.queryForObject("select count(*) from cabins c join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and c.active = true", Integer.class, ownerId);
        List<Map<String, Object>> cabinStates = jdbc.queryForList("select c.id as \"cabinId\", c.name as \"cabinName\", "
                + "case when exists (select 1 from device_events e join key_boxes b on b.id=e.key_box_id "
                + "join slots s on s.key_box_id=b.id where s.cabin_id=c.id and e.type in "
                + "('TAMPER','POWER_LOST','BATTERY_LOW','UNAUTHORIZED_DOOR_OPEN','DEVICE_OFFLINE','COMMAND_FAILED',"
                + "'ACCESS_LOCKED_OUT','KEY_NOT_RETURNED') and e.occurred_at >= now() - interval '24 hours') then 'ALERT' "
                + "when exists (select 1 from reservations r where r.cabin_id=c.id and r.status='CHECKED_IN' "
                + "and r.check_in_at <= now() and r.check_out_at > now()) then 'OCCUPIED' "
                + "when exists (select 1 from cleaning_tasks t where t.cabin_id=c.id and t.status <> 'CLEAN' "
                + "and t.scheduled_at >= now() - interval '2 days') then 'TO_CLEAN' "
                + "when exists (select 1 from slots s join key_boxes b on b.id=s.key_box_id where s.cabin_id=c.id and not b.online) then 'OFFLINE' "
                + "else 'FREE' end as status from cabins c join properties p on p.id=c.property_id "
                + "where p.owner_id=? and c.active=true order by c.name", ownerId);
        Integer activeAlerts = jdbc.queryForObject("select count(*) from device_events e join key_boxes b on b.id=e.key_box_id "
                + "where b.owner_id=? and e.type in ('TAMPER','POWER_LOST','BATTERY_LOW','UNAUTHORIZED_DOOR_OPEN','DEVICE_OFFLINE'," 
                + "'COMMAND_FAILED','ACCESS_LOCKED_OUT','KEY_NOT_RETURNED') and e.occurred_at >= now() - interval '24 hours'", Integer.class, ownerId);
        PaymentsDueService.PaymentsDue paymentsDue = payments.forOwner(ownerId, clock.instant());
        counts.put("payments_overdue", paymentsDue.overdueCount());
        counts.put("payments_due", paymentsDue.upcomingCount());
        counts.put("alerts_24h", activeAlerts == null ? 0 : activeAlerts);
        List<Map<String, Object>> alerts = jdbc.queryForList("select e.id,e.type,e.occurred_at as \"occurredAt\", "
                + "e.slot_number as \"slotNumber\",c.id as \"cabinId\",c.name as \"cabinName\" "
                + "from device_events e join key_boxes b on b.id=e.key_box_id "
                + "left join slots s on s.key_box_id=b.id and (e.slot_number is null or s.slot_number=e.slot_number) "
                + "left join cabins c on c.id=s.cabin_id "
                + "where b.owner_id=? and e.type in ('TAMPER','POWER_LOST','BATTERY_LOW','UNAUTHORIZED_DOOR_OPEN',"
                + "'DEVICE_OFFLINE','COMMAND_FAILED','ACCESS_LOCKED_OUT','KEY_NOT_RETURNED') "
                + "and e.occurred_at >= now() - interval '24 hours' order by e.occurred_at desc,e.id desc limit 10", ownerId);
        return Map.of("counts", counts, "upcoming", recent, "activeCabins", cabins == null ? 0 : cabins,
                "cabinStates", cabinStates, "alerts", alerts, "paymentsDue", paymentsDue.items());
    }
}
