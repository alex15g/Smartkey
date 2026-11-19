package com.smartkey.payment;

import java.math.BigDecimal;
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

    //money still held: payments minus refunds
    private static final String NET_PAID = "(coalesce((select sum(pay.amount) from reservation_payments pay "
            + "where pay.reservation_id = r.id), 0) - coalesce((select sum(rf.amount) from reservation_refunds rf "
            + "where rf.reservation_id = r.id), 0))";

    private static final String OWNER_FILTER = "and p.owner_id = ? ";

    private static final String ITEMS = itemsSql(OWNER_FILTER);
    private static final String ITEMS_OF_ALL_OWNERS = itemsSql("");

    private static String itemsSql(String ownerFilter) {
        String active = "from reservations r join cabins c on c.id = r.cabin_id "
                + "join properties p on p.id = c.property_id "
                + "where r.status not in ('CANCELLED', 'REJECTED') " + ownerFilter;
        return "select r.id, c.name as cabin_name, r.guest_name, p.owner_id, r.price_currency, 'DEPOSIT' as kind, "
                + "r.deposit_due_at as due_at, greatest(r.deposit_amount - " + NET_PAID + ", 0) as open_amount "
                + active
                + "and r.deposit_amount > 0 and r.deposit_due_at is not null and r.deposit_due_at < ? "
                + "and r.payment_status in ('NOT_RECORDED', 'PENDING', 'PARTIAL') "
                + "union all "
                + "select r.id, c.name, r.guest_name, p.owner_id, r.price_currency, 'BALANCE', r.balance_due_at, "
                + "greatest(r.total_price - " + NET_PAID + ", 0) " + active
                + "and r.balance_due_at is not null and r.balance_due_at < ? and r.payment_status <> 'PAID' "
                + "order by due_at, id";
    }

    public record PaymentDue(UUID reservationId, String cabinName, String guestName, String kind,
                             Instant dueAt, boolean overdue) {
    }

    public record OverdueItem(UUID ownerId, UUID reservationId, String cabinName, String guestName, String kind,
                              Instant dueAt, BigDecimal openAmount, String currency) {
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

    //every open deposit or balance whose due date has passed, for the owner alerts
    public List<OverdueItem> overdueForAllOwners(Instant now) {
        Timestamp limit = Timestamp.from(now);
        return jdbc.query(ITEMS_OF_ALL_OWNERS, (rs, row) -> new OverdueItem(rs.getObject("owner_id", UUID.class),
                rs.getObject("id", UUID.class), rs.getString("cabin_name"), rs.getString("guest_name"),
                rs.getString("kind"), rs.getTimestamp("due_at").toInstant(), rs.getBigDecimal("open_amount"),
                rs.getString("price_currency")), limit, limit);
    }
}
