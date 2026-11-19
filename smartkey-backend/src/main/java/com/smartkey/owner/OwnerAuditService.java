package com.smartkey.owner;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OwnerAuditService {

    private final JdbcTemplate jdbc;

    public OwnerAuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void record(UUID ownerId, String action, String entityType, UUID entityId, String detail) {
        String safeDetail = detail == null ? null : detail.substring(0, Math.min(1000, detail.length()));
        jdbc.update("insert into owner_audit_log(owner_id,action,entity_type,entity_id,detail) values (?,?,?,?,?)",
                ownerId, action, entityType, entityId, safeDetail);
    }

    //entries about the reservation itself and about its payments, the caller checks the ownership first
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listForReservation(UUID ownerId, UUID reservationId, int requestedLimit) {
        int limit = Math.max(1, Math.min(200, requestedLimit));
        return jdbc.queryForList("select id, action, entity_type as \"entityType\", entity_id as \"entityId\", "
                + "detail, created_at as \"createdAt\" from owner_audit_log where owner_id=? and "
                + "((entity_type='RESERVATION' and entity_id=?) or (entity_type='PAYMENT' and entity_id in "
                + "(select id from reservation_payments where reservation_id=? "
                + "union all select id from reservation_refunds where reservation_id=?))) "
                + "order by created_at desc,id desc limit ?", ownerId, reservationId, reservationId, reservationId,
                limit);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID ownerId, Instant from, Instant to, int requestedLimit) {
        int limit = Math.max(1, Math.min(200, requestedLimit));
        return jdbc.queryForList("select id, action, entity_type as \"entityType\", entity_id as \"entityId\", "
                + "detail, created_at as \"createdAt\" from owner_audit_log where owner_id=? and created_at>=? "
                + "and created_at<? order by created_at desc,id desc limit ?",
                ownerId, Timestamp.from(from), Timestamp.from(to), limit);
    }
}
