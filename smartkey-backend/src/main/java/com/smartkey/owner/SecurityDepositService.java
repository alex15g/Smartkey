package com.smartkey.owner;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

//the damage deposit is tracked by hand and is separate from the booking deposit and its payments
@Service
public class SecurityDepositService {

    private static final List<String> OUTCOMES = List.of("RETURNED", "PARTIALLY_WITHHELD", "WITHHELD");
    private static final List<String> STATUSES = List.of("PENDING", "COLLECTED", "RETURNED", "PARTIALLY_WITHHELD",
            "WITHHELD");
    private static final List<String> BLOCKED_RESERVATIONS = List.of("PENDING", "CANCELLED", "REJECTED");
    private static final String OWNER_SELECT = "select d.id,d.reservation_id as \"reservationId\", "
            + "d.incident_id as \"incidentId\",c.name as \"cabinName\",r.guest_name as \"guestName\", "
            + "r.check_in_at as \"checkInAt\",r.check_out_at as \"checkOutAt\",d.amount,d.currency,d.status, "
            + "d.withheld_amount as \"withheldAmount\",d.owner_note as \"ownerNote\",d.collected_at as \"collectedAt\", "
            + "d.settled_at as \"settledAt\",d.created_at as \"createdAt\" from security_deposits d "
            + "join reservations r on r.id=d.reservation_id join cabins c on c.id=r.cabin_id "
            + "join properties p on p.id=c.property_id where p.owner_id=? ";

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;

    public SecurityDepositService(JdbcTemplate jdbc, OwnerAuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID ownerId, UUID reservationId, String status) {
        String sql = OWNER_SELECT;
        List<Object> args = new ArrayList<>(List.of(ownerId));
        if (reservationId != null) {
            sql += "and d.reservation_id=? ";
            args.add(reservationId);
        }
        if (status != null && !status.isBlank()) {
            if (!STATUSES.contains(status)) throw new BusinessRuleException("unsupported deposit status");
            sql += "and d.status=? ";
            args.add(status);
        }
        return jdbc.queryForList(sql + "order by d.updated_at desc, d.id desc", args.toArray());
    }

    @Transactional
    public Map<String, Object> create(UUID ownerId, SecurityDepositRequest request) {
        if (request.reservationId() == null) throw new BusinessRuleException("reservationId is required");
        var reservation = jdbc.queryForList("select r.status,r.cabin_id from reservations r "
                + "join cabins c on c.id=r.cabin_id join properties p on p.id=c.property_id "
                + "where r.id=? and p.owner_id=?", request.reservationId(), ownerId);
        if (reservation.isEmpty()) throw new NotFoundException("reservation not found");
        if (BLOCKED_RESERVATIONS.contains(String.valueOf(reservation.get(0).get("status")))) {
            throw new BusinessRuleException("a deposit needs a confirmed reservation");
        }
        requireIncident(ownerId, request.incidentId(), (UUID) reservation.get(0).get("cabin_id"));
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("insert into security_deposits(id,reservation_id,incident_id,amount,currency,owner_note) "
                            + "values (?,?,?,?,?,?)", id, request.reservationId(), request.incidentId(),
                    request.amount(), request.currency(), blankToNull(request.ownerNote()));
        } catch (DuplicateKeyException exception) {
            throw new ConflictException("a deposit already exists for this reservation");
        }
        String detail = new AuditChanges().value("amount", null, request.amount())
                .value("currency", null, request.currency()).toDetail();
        audit.record(ownerId, "SECURITY_DEPOSIT_CREATED", "SECURITY_DEPOSIT", id, detail);
        return get(ownerId, id);
    }

    @Transactional
    public Map<String, Object> update(UUID ownerId, UUID id, SecurityDepositRequest request) {
        Map<String, Object> before = get(ownerId, id);
        requireStatus(before, "PENDING", "only a pending deposit can be edited");
        UUID cabinId = jdbc.queryForObject("select cabin_id from reservations where id=?", UUID.class,
                before.get("reservationId"));
        requireIncident(ownerId, request.incidentId(), cabinId);
        jdbc.update("update security_deposits set incident_id=?,amount=?,currency=?,owner_note=?,updated_at=now() "
                        + "where id=?", request.incidentId(), request.amount(), request.currency(),
                blankToNull(request.ownerNote()), id);
        AuditChanges changes = new AuditChanges()
                .value("amount", before.get("amount"), request.amount())
                .value("currency", before.get("currency"), request.currency())
                .value("incident", before.get("incidentId"), request.incidentId())
                .touched("note", before.get("ownerNote"), blankToNull(request.ownerNote()));
        audit.record(ownerId, "SECURITY_DEPOSIT_UPDATED", "SECURITY_DEPOSIT", id, changes.toDetail());
        return get(ownerId, id);
    }

    @Transactional
    public Map<String, Object> collect(UUID ownerId, UUID id) {
        Map<String, Object> before = get(ownerId, id);
        requireStatus(before, "PENDING", "only a pending deposit can be collected");
        jdbc.update("update security_deposits set status='COLLECTED',collected_at=now(),updated_at=now() where id=?", id);
        audit.record(ownerId, "SECURITY_DEPOSIT_COLLECTED", "SECURITY_DEPOSIT", id,
                new AuditChanges().value("status", "PENDING", "COLLECTED").toDetail());
        return get(ownerId, id);
    }

    @Transactional
    public Map<String, Object> settle(UUID ownerId, UUID id, SecurityDepositSettlement request) {
        Map<String, Object> before = get(ownerId, id);
        requireStatus(before, "COLLECTED", "only a collected deposit can be settled");
        if (!OUTCOMES.contains(request.outcome())) throw new BusinessRuleException("unsupported deposit outcome");
        BigDecimal amount = (BigDecimal) before.get("amount");
        BigDecimal withheld = switch (request.outcome()) {
            case "RETURNED" -> BigDecimal.ZERO;
            case "WITHHELD" -> amount;
            default -> request.withheldAmount();
        };
        if ("PARTIALLY_WITHHELD".equals(request.outcome())
                && (withheld == null || withheld.signum() <= 0 || withheld.compareTo(amount) >= 0)) {
            throw new BusinessRuleException("a partial withholding must be more than zero and less than the deposit");
        }
        String note = blankToNull(request.ownerNote());
        jdbc.update("update security_deposits set status=?,withheld_amount=?,owner_note=coalesce(?,owner_note), "
                        + "settled_at=now(),updated_at=now() where id=?", request.outcome(), withheld, note, id);
        AuditChanges changes = new AuditChanges().value("status", "COLLECTED", request.outcome())
                .value("withheldAmount", before.get("withheldAmount"), withheld)
                .touched("note", before.get("ownerNote"), note == null ? before.get("ownerNote") : note);
        audit.record(ownerId, "SECURITY_DEPOSIT_SETTLED", "SECURITY_DEPOSIT", id, changes.toDetail());
        return get(ownerId, id);
    }

    @Transactional
    public void delete(UUID ownerId, UUID id) {
        Map<String, Object> before = get(ownerId, id);
        requireStatus(before, "PENDING", "only a pending deposit can be deleted");
        jdbc.update("delete from security_deposits where id=?", id);
        audit.record(ownerId, "SECURITY_DEPOSIT_DELETED", "SECURITY_DEPOSIT", id,
                new AuditChanges().value("amount", before.get("amount"), null).toDetail());
    }

    //a deposit of another owner is reported as missing
    private Map<String, Object> get(UUID ownerId, UUID id) {
        var rows = jdbc.queryForList(OWNER_SELECT + "and d.id=?", ownerId, id);
        if (rows.isEmpty()) throw new NotFoundException("deposit not found");
        return rows.get(0);
    }

    private void requireStatus(Map<String, Object> deposit, String expected, String message) {
        if (!expected.equals(deposit.get("status"))) throw new BusinessRuleException(message);
    }

    //the incident must belong to the owner and to the cabin of the reservation
    private void requireIncident(UUID ownerId, UUID incidentId, UUID cabinId) {
        if (incidentId == null) return;
        Boolean found = jdbc.queryForObject("select exists(select 1 from incidents i join cabins c on c.id=i.cabin_id "
                + "join properties p on p.id=c.property_id where i.id=? and p.owner_id=? and i.cabin_id=?)",
                Boolean.class, incidentId, ownerId, cabinId);
        if (!Boolean.TRUE.equals(found)) throw new NotFoundException("incident not found");
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
