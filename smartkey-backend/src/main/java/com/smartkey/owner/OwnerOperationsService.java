package com.smartkey.owner;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.reservation.service.ReservationCheckedOutEvent;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class OwnerOperationsService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;
    private final CleaningChecklistService checklist;
    private final TradeContactService contacts;
    private final ApplicationEventPublisher events;

    public OwnerOperationsService(JdbcTemplate jdbc, OwnerAuditService audit, CleaningChecklistService checklist,
                                  TradeContactService contacts, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.checklist = checklist;
        this.contacts = contacts;
        this.events = events;
    }

    //the cleaning starts when the key is really back, which can be earlier or later than the planned check-out
    @Transactional
    @EventListener
    public void onCheckedOut(ReservationCheckedOutEvent event) {
        jdbc.update("insert into cleaning_tasks(reservation_id, cabin_id, scheduled_at) "
                        + "select r.id, r.cabin_id, ? from reservations r where r.id = ? "
                        + "on conflict (reservation_id) do nothing",
                Timestamp.from(event.checkedOutAt()), event.reservationId());
        checklist.snapshot(event.reservationId());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> cleaningTasks(UUID ownerId, Instant from, Instant to, UUID cabinId) {
        String sql = "select t.id, t.reservation_id as \"reservationId\", t.cabin_id as \"cabinId\", "
                + "c.name as \"cabinName\", r.guest_name as \"guestName\", t.status, t.scheduled_at as \"scheduledAt\", "
                + "t.owner_note as \"ownerNote\", t.started_at as \"startedAt\", t.completed_at as \"completedAt\" "
                + "from cleaning_tasks t join reservations r on r.id=t.reservation_id join cabins c on c.id=t.cabin_id "
                + "join properties p on p.id=c.property_id where p.owner_id=? and t.scheduled_at < ? and t.scheduled_at >= ? ";
        if (cabinId != null) sql += "and t.cabin_id = ? ";
        sql += "order by t.scheduled_at, t.id";
        if (cabinId == null) return jdbc.queryForList(sql, ownerId, Timestamp.from(to), Timestamp.from(from));
        return jdbc.queryForList(sql, ownerId, Timestamp.from(to), Timestamp.from(from), cabinId);
    }

    @Transactional
    public Map<String, Object> updateCleaningTask(UUID ownerId, UUID taskId, String status, String note) {
        if (!List.of("TO_CLEAN", "IN_PROGRESS", "CLEAN").contains(status)) {
            throw new BusinessRuleException("unsupported cleaning task status");
        }
        requireOwnedCleaningTask(ownerId, taskId);
        if ("CLEAN".equals(status)) checklist.requireComplete(taskId);
        int changed = jdbc.update("update cleaning_tasks t set status=?, owner_note=?, "
                        + "started_at=case when ?='IN_PROGRESS' then coalesce(started_at, now()) else started_at end, "
                        + "completed_at=case when ?='CLEAN' then now() when ?='TO_CLEAN' then null else completed_at end, "
                        + "updated_at=now() from cabins c, properties p where t.id=? and c.id=t.cabin_id "
                        + "and p.id=c.property_id and p.owner_id=?",
                status, blankToNull(note), status, status, status, taskId, ownerId);
        if (changed == 0) throw new NotFoundException("cleaning task not found");
        audit.record(ownerId, "CLEANING_TASK_UPDATED", "CLEANING_TASK", taskId, "status=" + status);
        if ("CLEAN".equals(status)) events.publishEvent(new CleaningTaskCompletedEvent(taskId));
        return jdbc.queryForMap("select t.id, t.cabin_id as \"cabinId\", c.name as \"cabinName\", "
                + "t.status, t.scheduled_at as \"scheduledAt\", t.owner_note as \"ownerNote\", "
                + "t.started_at as \"startedAt\", t.completed_at as \"completedAt\" from cleaning_tasks t "
                + "join cabins c on c.id=t.cabin_id join properties p on p.id=c.property_id "
                + "where t.id=? and p.owner_id=?", taskId, ownerId);
    }

    @Transactional
    public String createCleaningShareLink(UUID ownerId, UUID taskId) {
        requireOwnedCleaningTask(ownerId, taskId);
        byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
        String raw = HexFormat.of().formatHex(bytes);
        jdbc.update("insert into cleaning_task_access_tokens(task_id, token_hash, expires_at, revoked_at) "
                        + "values (?, ?, ?, null) on conflict (task_id) do update set token_hash=excluded.token_hash, "
                        + "expires_at=excluded.expires_at, revoked_at=null",
                taskId, hash(raw), Timestamp.from(Instant.now().plusSeconds(30L * 24 * 60 * 60)));
        audit.record(ownerId, "CLEANING_LINK_CREATED", "CLEANING_TASK", taskId, "access link rotated");
        return raw;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> publicCleaningTask(String token) {
        Map<String, Object> task = jdbc.query("select t.id, c.name as \"cabinName\", t.status, t.scheduled_at as \"scheduledAt\" "
                        + "from cleaning_task_access_tokens x join cleaning_tasks t on t.id=x.task_id "
                        + "join cabins c on c.id=t.cabin_id where x.token_hash=? and x.revoked_at is null and x.expires_at > now()",
                result -> result.next() ? Map.of("id", result.getObject("id"), "cabinName", result.getString("cabinName"),
                        "status", result.getString("status"), "scheduledAt", result.getTimestamp("scheduledAt").toInstant()) : null,
                hash(token));
        if (task == null) throw new NotFoundException("cleaning task not found");
        return task;
    }

    @Transactional
    public Map<String, Object> updatePublicCleaningTask(String token, String status) {
        UUID taskId = jdbc.query("select task_id from cleaning_task_access_tokens where token_hash=? and revoked_at is null and expires_at > now() for update",
                result -> result.next() ? result.getObject(1, UUID.class) : null, hash(token));
        if (taskId == null) throw new NotFoundException("cleaning task not found");
        return updateCleaningTaskByToken(taskId, status);
    }

    @Transactional
    public Map<String, Object> createMaintenanceTicket(UUID ownerId, MaintenanceTicketRequest request) {
        requireOwnedCabin(ownerId, request.cabinId());
        contacts.requireAssignable(ownerId, request.contactId());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into maintenance_tickets(id,cabin_id,created_by,title,category,description,cost,currency,opened_at,contact_id) "
                        + "values (?,?,?,?,?,?,?,?,?,?)", id, request.cabinId(), ownerId, request.title().trim(),
                request.category().trim(), blankToNull(request.description()), request.cost(), request.currency(),
                Date.valueOf(request.openedAt()), request.contactId());
        recordMaintenanceEvent(id, ownerId, "CREATED", request.title().trim());
        audit.record(ownerId, "MAINTENANCE_TICKET_CREATED", "MAINTENANCE_TICKET", id, request.category().trim());
        return maintenanceTicket(ownerId, id);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> maintenanceTickets(UUID ownerId, UUID cabinId, String status) {
        String sql = "select t.id,t.cabin_id as \"cabinId\",c.name as \"cabinName\",t.title,t.category,t.description, "
                + "t.status,t.cost,t.currency,t.opened_at as \"openedAt\",t.resolved_at as \"resolvedAt\",t.updated_at as \"updatedAt\", "
                + "t.contact_id as \"contactId\" "
                + "from maintenance_tickets t join cabins c on c.id=t.cabin_id join properties p on p.id=c.property_id "
                + "where p.owner_id=? ";
        if (cabinId != null) sql += "and t.cabin_id=? ";
        if (status != null && !status.isBlank()) sql += "and t.status=? ";
        sql += "order by t.updated_at desc, t.id desc";
        if (cabinId != null && status != null && !status.isBlank()) return jdbc.queryForList(sql, ownerId, cabinId, status);
        if (cabinId != null) return jdbc.queryForList(sql, ownerId, cabinId);
        if (status != null && !status.isBlank()) return jdbc.queryForList(sql, ownerId, status);
        return jdbc.queryForList(sql, ownerId);
    }

    @Transactional
    public Map<String, Object> updateMaintenanceTicket(UUID ownerId, UUID id, MaintenanceTicketUpdate request) {
        Map<String, Object> before = maintenanceTicket(ownerId, id);
        if (!List.of("OPEN", "IN_PROGRESS", "RESOLVED").contains(request.status())) {
            throw new BusinessRuleException("unsupported maintenance ticket status");
        }
        contacts.requireAssignable(ownerId, request.contactId());
        jdbc.update("update maintenance_tickets t set status=?, description=?, cost=?, contact_id=?, "
                        + "resolved_at=case when ?='RESOLVED' then now() else null end, updated_at=now() "
                        + "from cabins c, properties p where t.id=? and c.id=t.cabin_id and p.id=c.property_id and p.owner_id=?",
                request.status(), blankToNull(request.description()), request.cost(), request.contactId(),
                request.status(), id, ownerId);
        recordMaintenanceEvent(id, ownerId, "UPDATED", "status=" + request.status() + "; cost=" + request.cost());
        audit.record(ownerId, "MAINTENANCE_TICKET_UPDATED", "MAINTENANCE_TICKET", id,
                "status=" + request.status() + "; cost=" + request.cost());
        return maintenanceTicket(ownerId, id);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> maintenanceHistory(UUID ownerId, UUID id) {
        maintenanceTicket(ownerId, id);
        return jdbc.queryForList("select e.id,e.action,e.detail,e.created_at as \"createdAt\" from maintenance_ticket_events e "
                + "join maintenance_tickets t on t.id=e.ticket_id join cabins c on c.id=t.cabin_id "
                + "join properties p on p.id=c.property_id where t.id=? and p.owner_id=? order by e.created_at desc,e.id desc", id, ownerId);
    }

    private Map<String, Object> updateCleaningTaskByToken(UUID id, String status) {
        if (!List.of("IN_PROGRESS", "CLEAN").contains(status)) throw new BusinessRuleException("unsupported cleaning task status");
        if ("CLEAN".equals(status)) checklist.requireComplete(id);
        int changed = jdbc.update("update cleaning_tasks set status=?, started_at=case when ?='IN_PROGRESS' then coalesce(started_at,now()) else started_at end, "
                + "completed_at=case when ?='CLEAN' then now() else completed_at end, updated_at=now() where id=?", status, status, status, id);
        if (changed == 0) throw new NotFoundException("cleaning task not found");
        if ("CLEAN".equals(status)) events.publishEvent(new CleaningTaskCompletedEvent(id));
        return jdbc.queryForMap("select t.id,c.name as \"cabinName\",t.status,t.scheduled_at as \"scheduledAt\" "
                + "from cleaning_tasks t join cabins c on c.id=t.cabin_id where t.id=?", id);
    }

    private void requireOwnedCleaningTask(UUID ownerId, UUID taskId) {
        Boolean owned = jdbc.queryForObject("select exists(select 1 from cleaning_tasks t join cabins c on c.id=t.cabin_id "
                + "join properties p on p.id=c.property_id where t.id=? and p.owner_id=?)", Boolean.class, taskId, ownerId);
        if (!Boolean.TRUE.equals(owned)) throw new NotFoundException("cleaning task not found");
    }

    private void requireOwnedCabin(UUID ownerId, UUID cabinId) {
        Boolean owned = jdbc.queryForObject("select exists(select 1 from cabins c join properties p on p.id=c.property_id "
                + "where c.id=? and p.owner_id=?)", Boolean.class, cabinId, ownerId);
        if (!Boolean.TRUE.equals(owned)) throw new NotFoundException("cabin not found");
    }

    //a ticket of another owner is reported as missing, so no update or history entry can touch it
    private Map<String, Object> maintenanceTicket(UUID ownerId, UUID id) {
        Map<String, Object> ticket = jdbc.query("select t.id,t.cabin_id as \"cabinId\",c.name as \"cabinName\",t.title,t.category,t.description, "
                        + "t.status,t.cost,t.currency,t.opened_at as \"openedAt\",t.resolved_at as \"resolvedAt\",t.updated_at as \"updatedAt\", "
                        + "t.contact_id as \"contactId\" "
                        + "from maintenance_tickets t join cabins c on c.id=t.cabin_id join properties p on p.id=c.property_id "
                        + "where t.id=? and p.owner_id=?", result -> result.next() ? withContact(Map.ofEntries(
                        Map.entry("id", result.getObject("id")), Map.entry("cabinId", result.getObject("cabinId")),
                        Map.entry("cabinName", result.getString("cabinName")), Map.entry("title", result.getString("title")),
                        Map.entry("category", result.getString("category")), Map.entry("description", result.getString("description") == null ? "" : result.getString("description")),
                        Map.entry("status", result.getString("status")), Map.entry("cost", result.getBigDecimal("cost") == null ? BigDecimal.ZERO : result.getBigDecimal("cost")),
                        Map.entry("currency", result.getString("currency")), Map.entry("openedAt", result.getDate("openedAt").toLocalDate()),
                        Map.entry("updatedAt", result.getTimestamp("updatedAt").toInstant())), result.getObject("contactId")) : null, id, ownerId);
        if (ticket == null) throw new NotFoundException("maintenance ticket not found");
        return ticket;
    }

    //the contact can be null, which Map.ofEntries does not allow
    private Map<String, Object> withContact(Map<String, Object> ticket, Object contactId) {
        Map<String, Object> copy = new HashMap<>(ticket);
        copy.put("contactId", contactId);
        return copy;
    }

    private void recordMaintenanceEvent(UUID ticketId, UUID actorId, String action, String detail) {
        jdbc.update("insert into maintenance_ticket_events(ticket_id,actor_id,action,detail) values (?,?,?,?)",
                ticketId, actorId, action, detail);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
