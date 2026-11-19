package com.smartkey.owner;

import java.time.Clock;
import java.time.Instant;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
public class OwnerReportController {

    private final JdbcTemplate jdbc;
    private final OwnerReportPdfService pdf;
    private final OwnerAuditService audit;
    private final Clock clock;

    public OwnerReportController(JdbcTemplate jdbc, OwnerReportPdfService pdf, OwnerAuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.pdf = pdf;
        this.audit = audit;
        this.clock = clock;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(@RequestParam Instant from, @RequestParam Instant to,
                                       @AuthenticationPrincipal Jwt jwt) {
        UUID ownerId = UUID.fromString(jwt.getSubject());
        List<Map<String, Object>> byCurrency = jdbc.queryForList("select r.price_currency as currency, count(*) as reservations, "
                + "coalesce(sum(r.total_price) filter (where r.status not in ('CANCELLED','REJECTED')), 0) as booking_value, "
                + "coalesce(sum(coalesce((select sum(pay.amount) from reservation_payments pay where pay.reservation_id = r.id), 0) "
                + "- coalesce((select sum(rf.amount) from reservation_refunds rf where rf.reservation_id = r.id), 0)), 0) as collected "
                + "from reservations r join cabins c on c.id = r.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and r.created_at >= ? and r.created_at < ? group by r.price_currency order by r.price_currency",
                ownerId, Timestamp.from(from), Timestamp.from(to));
        List<Map<String, Object>> statuses = jdbc.queryForList("select r.status, count(*) as count from reservations r "
                + "join cabins c on c.id = r.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and r.created_at >= ? and r.created_at < ? group by r.status order by r.status",
                ownerId, Timestamp.from(from), Timestamp.from(to));
        List<Map<String, Object>> bySource = jdbc.queryForList("select r.source, count(*) as count from reservations r "
                + "join cabins c on c.id = r.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and r.check_in_at < ? and r.check_out_at > ? "
                + "and r.status not in ('CANCELLED','REJECTED') group by r.source order by r.source",
                ownerId, Timestamp.from(to), Timestamp.from(from));
        List<Map<String, Object>> byCabin = cabinMetrics(ownerId, from, to);
        List<Map<String, Object>> monthly = jdbc.queryForList("select to_char(date_trunc('month', r.check_in_at), 'YYYY-MM') as month, "
                + "r.price_currency as currency, count(*) as reservations, coalesce(sum(r.total_price), 0) as booking_value "
                + "from reservations r join cabins c on c.id = r.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and r.status not in ('CANCELLED','REJECTED') and r.check_in_at < ? and r.check_out_at > ? "
                + "group by date_trunc('month', r.check_in_at), r.price_currency order by date_trunc('month', r.check_in_at), r.price_currency",
                ownerId, Timestamp.from(to), Timestamp.from(from));
        List<Map<String, Object>> expenses = jdbc.queryForList("select e.currency, coalesce(sum(e.amount), 0) as total "
                + "from owner_expenses e join cabins c on c.id = e.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and e.spent_at >= ? and e.spent_at < ? group by e.currency order by e.currency",
                ownerId, java.sql.Date.from(from), java.sql.Date.from(to));
        return Map.of("from", from, "to", to, "byCurrency", byCurrency, "statuses", statuses,
                "bySource", bySource, "byCabin", byCabin, "monthly", monthly, "expenses", expenses);
    }

    @GetMapping(value = "/summary.csv", produces = "text/csv")
    public ResponseEntity<byte[]> csv(@RequestParam Instant from, @RequestParam Instant to,
                                      @AuthenticationPrincipal Jwt jwt) {
        List<Map<String, Object>> rows = cabinMetrics(UUID.fromString(jwt.getSubject()), from, to);
        StringBuilder csv = new StringBuilder("cabin,currency,reservations,booking_value,collected,expenses,net_profit,occupied_nights,occupancy_percent,average_nightly_rate,average_stay_nights\r\n");
        for (Map<String, Object> row : rows) {
            csv.append(csvCell(row.get("cabinName"))).append(',').append(csvCell(row.get("currency"))).append(',')
                    .append(csvCell(row.get("reservations"))).append(',').append(csvCell(row.get("bookingValue"))).append(',')
                    .append(csvCell(row.get("collected"))).append(',').append(csvCell(row.get("expenses"))).append(',')
                    .append(csvCell(row.get("netProfit"))).append(',').append(csvCell(row.get("occupiedNights"))).append(',')
                    .append(csvCell(row.get("occupancyPercent"))).append(',').append(csvCell(row.get("averageNightlyRate"))).append(',')
                    .append(csvCell(row.get("averageStayNights"))).append("\r\n");
        }
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=smartkey-report.csv")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8)).body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping(value = "/summary.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdf(@RequestParam Instant from, @RequestParam Instant to,
                                      @AuthenticationPrincipal Jwt jwt) {
        UUID ownerId = UUID.fromString(jwt.getSubject());
        byte[] document = pdf.render(cabinMetrics(ownerId, from, to), from, to, clock.instant());
        //a report has no entity of its own, so the owner id is used
        audit.record(ownerId, "REPORT_PDF_DOWNLOADED", "REPORT", ownerId, "period " + from + " to " + to);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("smartkey-report.pdf").build().toString())
                .body(document);
    }

    private List<Map<String, Object>> cabinMetrics(UUID ownerId, Instant from, Instant to) {
        return jdbc.queryForList("with stays as (select r.id, r.cabin_id, r.price_currency as currency, r.status, r.total_price, "
                + "greatest(r.check_in_at, ?) as overlap_start, least(r.check_out_at, ?) as overlap_end, "
                + "extract(epoch from (r.check_out_at - r.check_in_at)) / 86400.0 as stay_nights "
                + "from reservations r join cabins c on c.id = r.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? and r.status not in ('CANCELLED','REJECTED') and r.check_in_at < ? and r.check_out_at > ?), "
                + "payments as (select reservation_id, sum(amount) as collected from (select reservation_id, amount from reservation_payments "
                + "union all select reservation_id, -amount from reservation_refunds) money group by reservation_id), "
                + "costs as (select cabin_id, currency, sum(amount) as expenses from ("
                + "select e.cabin_id,e.currency,e.amount from owner_expenses e join cabins ec on ec.id=e.cabin_id "
                + "join properties ep on ep.id=ec.property_id where ep.owner_id=? and e.spent_at >= ? and e.spent_at < ? "
                + "union all select m.cabin_id,m.currency,m.cost as amount from maintenance_tickets m "
                + "join cabins mc on mc.id=m.cabin_id join properties mp on mp.id=mc.property_id "
                + "where mp.owner_id=? and m.opened_at >= ? and m.opened_at < ? and m.cost is not null) recorded_costs group by cabin_id,currency), "
                + "totals as (select s.cabin_id, s.currency, count(*) as reservations, sum(s.total_price) as booking_value, "
                + "sum(coalesce(payments.collected, 0)) as collected, sum(extract(epoch from (s.overlap_end-s.overlap_start))/86400.0) as occupied_nights, "
                + "avg(s.stay_nights) as average_stay_nights from stays s left join payments on payments.reservation_id=s.id "
                + "group by s.cabin_id,s.currency) "
                + "select c.name as \"cabinName\", coalesce(totals.currency, costs.currency) as currency, "
                + "coalesce(totals.reservations,0) as reservations, coalesce(totals.booking_value,0) as \"bookingValue\", "
                + "coalesce(totals.collected,0) as collected, coalesce(costs.expenses,0) as expenses, "
                + "coalesce(totals.collected,0)-coalesce(costs.expenses,0) as \"netProfit\", "
                + "round(totals.occupied_nights::numeric,2) as \"occupiedNights\", "
                + "round((coalesce(totals.occupied_nights,0) / nullif(extract(epoch from (?::timestamptz - ?::timestamptz))/86400.0,0) * 100)::numeric,2) as \"occupancyPercent\", "
                + "round((totals.booking_value / nullif(totals.occupied_nights,0))::numeric,2) as \"averageNightlyRate\", "
                + "round(totals.average_stay_nights::numeric,2) as \"averageStayNights\" "
                + "from totals full outer join costs on costs.cabin_id=totals.cabin_id and costs.currency=totals.currency "
                + "join cabins c on c.id=coalesce(totals.cabin_id,costs.cabin_id) "
                + "order by c.name, coalesce(totals.currency,costs.currency)", Timestamp.from(from), Timestamp.from(to), ownerId,
                Timestamp.from(to), Timestamp.from(from), ownerId, java.sql.Date.from(from), java.sql.Date.from(to),
                ownerId, java.sql.Date.from(from), java.sql.Date.from(to),
                Timestamp.from(to), Timestamp.from(from));
    }

    private String csvCell(Object value) {
        if (value == null) return "";
        String text = String.valueOf(value);
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
