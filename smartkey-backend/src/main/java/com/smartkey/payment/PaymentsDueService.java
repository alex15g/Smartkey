package com.smartkey.payment;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

//open deposits and balances of one owner that are overdue or due soon
@Service
public class PaymentsDueService {

    static final Duration UPCOMING_WINDOW = Duration.ofDays(7);
    static final int LIST_LIMIT = 10;

    private static final String ACTIVE_OWNED = "from reservations r join cabins c on c.id = r.cabin_id "
            + "join properties p on p.id = c.property_id "
            + "where p.owner_id = ? and r.status not in ('CANCELLED', 'REJECTED') ";

    private static final String ITEMS = "select r.id, c.name as cabin_name, r.guest_name, 'DEPOSIT' as kind, "
            + "r.deposit_due_at as due_at " + ACTIVE_OWNED
            + "and r.deposit_amount > 0 and r.deposit_due_at is not null and r.deposit_due_at < ? "
            + "and r.payment_status in ('NOT_RECORDED', 'PENDING', 'PARTIAL') "
            + "union all "
            + "select r.id, c.name, r.guest_name, 'BALANCE', r.balance_due_at " + ACTIVE_OWNED
            + "and r.balance_due_at is not null and r.balance_due_at < ? and r.payment_status <> 'PAID' "
            + "order by due_at, id";

    public record PaymentDue(UUID reservationId, String cabinName, String guestName, String kind,
                             Instant dueAt, boolean overdue) {
    }

    public record PaymentsDue(long overdueCount, long upcomingCount, List<PaymentDue> items) {
    }

    private final JdbcTemplate jdbc;

    public PaymentsDueService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PaymentsDue forOwner(UUID ownerId, Instant now) {
        Timestamp limit = Timestamp.from(now.plus(UPCOMING_WINDOW));
        List<PaymentDue> all = jdbc.query(ITEMS, (rs, row) -> {
            Instant dueAt = rs.getTimestamp("due_at").toInstant();
            return new PaymentDue(rs.getObject("id", UUID.class), rs.getString("cabin_name"),
                    rs.getString("guest_name"), rs.getString("kind"), dueAt, dueAt.isBefore(now));
        }, ownerId, limit, ownerId, limit);
        long overdue = all.stream().filter(PaymentDue::overdue).count();
        return new PaymentsDue(overdue, all.size() - overdue, all.stream().limit(LIST_LIMIT).toList());
    }
}
