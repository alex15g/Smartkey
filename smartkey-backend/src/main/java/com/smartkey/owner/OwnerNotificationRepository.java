package com.smartkey.owner;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.smartkey.messaging.domain.EmailContent;

@Repository
public class OwnerNotificationRepository {

    private final JdbcTemplate jdbc;

    public OwnerNotificationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID ownerId, String category, String title, String body, String entityType,
                       UUID entityId, UUID sourceId, Instant now) {
        insert(ownerId, category, title, body, entityType, entityId, sourceId, now, true);
    }

    //the row is stored with the email skipped, so the dispatcher never sends it
    public void insertInAppOnly(UUID ownerId, String category, String title, String body, String entityType,
                                UUID entityId, UUID sourceId, Instant now) {
        insert(ownerId, category, title, body, entityType, entityId, sourceId, now, false);
    }

    private void insert(UUID ownerId, String category, String title, String body, String entityType,
                        UUID entityId, UUID sourceId, Instant now, boolean email) {
        String safeTitle = title.substring(0, Math.min(160, title.length()));
        jdbc.update("insert into owner_notifications(owner_id,category,title,body,entity_type,entity_id,source_id,"
                        + "created_at,email_recipient,email_status,email_next_attempt_at) "
                        + "select ?,?,?,?,?,?,?,?,u.email,"
                        + "case when ? and u.email_verified then 'PENDING' else 'SKIPPED' end,? "
                        + "from users u where u.id=? on conflict(owner_id,category,source_id) do nothing",
                ownerId, category, safeTitle, body, entityType, entityId, sourceId,
                Timestamp.from(now), email, Timestamp.from(now), ownerId);
    }

    //confirmed stays near arrival whose latest code message is missing or not delivered, not alerted yet
    public List<StayWithoutCodes> findStaysWithoutDeliveredCodes(Instant now, Instant checkInBefore,
                                                                 Instant codesDueBefore) {
        return jdbc.query("select r.id,p.owner_id,c.name as cabin_name,r.guest_name from reservations r "
                        + "join cabins c on c.id=r.cabin_id join properties p on p.id=c.property_id "
                        + "left join lateral (select status,scheduled_at from guest_messages "
                        + "where reservation_id=r.id and message_type='D4_ACCESS_CODES' "
                        + "order by revision desc limit 1) d on true "
                        + "where r.status='CONFIRMED' and r.check_in_at<=? and r.check_out_at>? "
                        + "and (d.status is null or (d.status<>'SENT' and d.scheduled_at<=?)) "
                        + "and not exists (select 1 from owner_notifications n where n.owner_id=p.owner_id "
                        + "and n.category='ACCESS_CODES_MISSING' and n.source_id=r.id) order by r.check_in_at,r.id",
                (rs, rowNum) -> new StayWithoutCodes(rs.getObject("id", UUID.class),
                        rs.getObject("owner_id", UUID.class), rs.getString("cabin_name"), rs.getString("guest_name")),
                Timestamp.from(checkInBefore), Timestamp.from(now), Timestamp.from(codesDueBefore));
    }

    public record StayWithoutCodes(UUID reservationId, UUID ownerId, String cabinName, String guestName) {
    }

    public OwnerNotificationPage list(UUID ownerId, int requestedLimit) {
        int limit = Math.max(1, Math.min(200, requestedLimit));
        List<OwnerNotificationView> rows = jdbc.query("select id,category,title,body,entity_type as \"entityType\","
                        + "entity_id as \"entityId\",created_at as \"createdAt\",read_at as \"readAt\","
                        + "email_status as \"emailStatus\" from owner_notifications where owner_id=? "
                        + "order by created_at desc,id desc limit ?",
                (rs, rowNum) -> new OwnerNotificationView(rs.getObject("id", UUID.class), rs.getString("category"),
                        rs.getString("title"), rs.getString("body"), rs.getString("entityType"),
                        rs.getObject("entityId", UUID.class), rs.getTimestamp("createdAt").toInstant(),
                        rs.getTimestamp("readAt") == null ? null : rs.getTimestamp("readAt").toInstant(),
                        rs.getString("emailStatus")), ownerId, limit);
        Long unread = jdbc.queryForObject("select count(*) from owner_notifications where owner_id=? and read_at is null",
                Long.class, ownerId);
        return new OwnerNotificationPage(rows, unread == null ? 0 : unread);
    }

    public boolean markRead(UUID ownerId, UUID id, Instant now) {
        return jdbc.update("update owner_notifications set read_at=coalesce(read_at,?) where id=? and owner_id=?",
                Timestamp.from(now), id, ownerId) == 1;
    }

    public List<Map<String, Object>> claimDue(Instant now, Instant leaseBefore, int limit) {
        return jdbc.queryForList("with due as (select id from owner_notifications where "
                        + "(email_status in ('PENDING','RETRYING') and email_next_attempt_at<=?) "
                        + "or (email_status='PROCESSING' and email_processing_at<?) "
                        + "order by email_next_attempt_at,id for update skip locked limit ?) "
                        + "update owner_notifications n set email_status='PROCESSING',email_attempts=email_attempts+1,"
                        + "email_processing_at=? from due where n.id=due.id returning n.id,n.email_recipient as recipient,"
                        + "n.title,n.body,n.email_attempts as attempts",
                Timestamp.from(now), Timestamp.from(leaseBefore), limit, Timestamp.from(now));
    }

    public void markSent(UUID id) {
        jdbc.update("update owner_notifications set email_status='SENT',email_processing_at=null,email_last_error=null "
                + "where id=? and email_status='PROCESSING'", id);
    }

    public void markFailure(UUID id, int attempts, String category, boolean retry, Instant retryAt) {
        jdbc.update("update owner_notifications set email_status=?,email_processing_at=null,email_last_error=?,"
                        + "email_next_attempt_at=? where id=? and email_status='PROCESSING'",
                retry && attempts < 5 ? "RETRYING" : "FAILED", category,
                Timestamp.from(retryAt), id);
    }

    public EmailContent emailContent(String title, String body) {
        return new EmailContent("SmartKey: " + title.replace('\r', ' ').replace('\n', ' '),
                "<html><body><h1>" + escape(title) + "</h1><p>" + escape(body)
                        + "</p><p>Deschide portalul SmartKey pentru detalii.</p></body></html>");
    }

    private String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
