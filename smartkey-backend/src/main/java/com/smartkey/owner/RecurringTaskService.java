package com.smartkey.owner;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.shared.error.NotFoundException;

//owner defined tasks that open a maintenance ticket every interval_days days
@Service
public class RecurringTaskService {

    private static final String OWNER_SELECT = "select t.id,t.cabin_id as \"cabinId\",c.name as \"cabinName\", "
            + "t.title,t.category,t.description,t.contact_id as \"contactId\",tc.name as \"contactName\",t.currency, "
            + "t.interval_days as \"intervalDays\",t.next_due_date as \"nextDueDate\",t.active "
            + "from recurring_tasks t join cabins c on c.id=t.cabin_id join properties p on p.id=c.property_id "
            + "left join trade_contacts tc on tc.id=t.contact_id where t.owner_id=? and p.owner_id=? ";

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;
    private final TradeContactService contacts;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public RecurringTaskService(JdbcTemplate jdbc, OwnerAuditService audit, TradeContactService contacts,
                                PlatformTransactionManager transactionManager, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.contacts = contacts;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID ownerId, UUID cabinId) {
        String sql = OWNER_SELECT;
        List<Object> args = new ArrayList<>(List.of(ownerId, ownerId));
        if (cabinId != null) {
            sql += "and t.cabin_id=? ";
            args.add(cabinId);
        }
        return jdbc.queryForList(sql + "order by t.active desc, t.next_due_date, t.id", args.toArray());
    }

    @Transactional
    public Map<String, Object> create(UUID ownerId, RecurringTaskRequest request) {
        requireOwnedCabin(ownerId, request.cabinId());
        contacts.requireAssignable(ownerId, request.contactId());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into recurring_tasks(id,owner_id,cabin_id,title,category,description,contact_id,currency, "
                        + "interval_days,next_due_date) values (?,?,?,?,?,?,?,?,?,?)", id, ownerId, request.cabinId(),
                request.title().trim(), request.category().trim(), blankToNull(request.description()),
                request.contactId(), request.currency(), request.intervalDays(), Date.valueOf(request.nextDueDate()));
        String detail = new AuditChanges().value("intervalDays", null, request.intervalDays())
                .value("nextDueDate", null, request.nextDueDate()).toDetail();
        audit.record(ownerId, "RECURRING_TASK_CREATED", "RECURRING_TASK", id, detail);
        return get(ownerId, id);
    }

    @Transactional
    public Map<String, Object> update(UUID ownerId, UUID id, RecurringTaskRequest request) {
        Map<String, Object> before = get(ownerId, id);
        requireOwnedCabin(ownerId, request.cabinId());
        contacts.requireAssignable(ownerId, request.contactId());
        jdbc.update("update recurring_tasks set cabin_id=?,title=?,category=?,description=?,contact_id=?,currency=?, "
                        + "interval_days=?,next_due_date=?,updated_at=now() where id=? and owner_id=?",
                request.cabinId(), request.title().trim(), request.category().trim(), blankToNull(request.description()),
                request.contactId(), request.currency(), request.intervalDays(), Date.valueOf(request.nextDueDate()),
                id, ownerId);
        AuditChanges changes = new AuditChanges()
                .value("cabin", before.get("cabinId"), request.cabinId())
                .touched("title", before.get("title"), request.title().trim())
                .touched("category", before.get("category"), request.category().trim())
                .touched("description", before.get("description"), blankToNull(request.description()))
                .value("contact", before.get("contactId"), request.contactId())
                .value("currency", before.get("currency"), request.currency())
                .value("intervalDays", before.get("intervalDays"), request.intervalDays())
                .value("nextDueDate", before.get("nextDueDate").toString(), request.nextDueDate().toString());
        audit.record(ownerId, "RECURRING_TASK_UPDATED", "RECURRING_TASK", id, changes.toDetail());
        return get(ownerId, id);
    }

    //a task is only switched off, so the tickets it created keep their origin
    @Transactional
    public Map<String, Object> setActive(UUID ownerId, UUID id, boolean active) {
        get(ownerId, id);
        jdbc.update("update recurring_tasks set active=?,updated_at=now() where id=? and owner_id=?", active, id, ownerId);
        audit.record(ownerId, active ? "RECURRING_TASK_ACTIVATED" : "RECURRING_TASK_DEACTIVATED", "RECURRING_TASK", id,
                null);
        return get(ownerId, id);
    }

    //every task has its own transaction, so one failing task does not block the others
    public int generateDueTickets() {
        LocalDate latestUtcToday = LocalDate.now(clock.withZone(ZoneId.of("UTC"))).plusDays(1);
        var candidates = jdbc.queryForList("select t.id,p.timezone from recurring_tasks t "
                + "join cabins c on c.id=t.cabin_id join properties p on p.id=c.property_id "
                + "where t.active and t.next_due_date <= ? order by t.next_due_date, t.id", Date.valueOf(latestUtcToday));
        int created = 0;
        for (var candidate : candidates) {
            LocalDate today = LocalDate.now(clock.withZone(ZoneId.of((String) candidate.get("timezone"))));
            Boolean generated = transactions.execute(status -> generateOne((UUID) candidate.get("id"), today));
            if (Boolean.TRUE.equals(generated)) created++;
        }
        return created;
    }

    //the row lock and the unique index make a second run or a second instance a no-op
    private boolean generateOne(UUID taskId, LocalDate today) {
        var rows = jdbc.queryForList("select owner_id,cabin_id,title,category,description,contact_id,currency, "
                + "interval_days,next_due_date from recurring_tasks where id=? and active for update", taskId);
        if (rows.isEmpty()) return false;
        var task = rows.get(0);
        LocalDate due = ((Date) task.get("next_due_date")).toLocalDate();
        if (due.isAfter(today)) return false;
        UUID ownerId = (UUID) task.get("owner_id");
        int interval = (Integer) task.get("interval_days");
        //missed days produce one ticket, the next due date is the first one after today
        LocalDate next = due.plusDays((ChronoUnit.DAYS.between(due, today) / interval + 1) * interval);
        UUID ticketId = UUID.randomUUID();
        int inserted = jdbc.update("insert into maintenance_tickets(id,cabin_id,created_by,title,category,description, "
                        + "currency,opened_at,contact_id,recurring_task_id,due_date) values (?,?,?,?,?,?,?,?,?,?,?) "
                        + "on conflict do nothing", ticketId, task.get("cabin_id"), ownerId, task.get("title"),
                task.get("category"), task.get("description"), task.get("currency"), Date.valueOf(due),
                task.get("contact_id"), taskId, Date.valueOf(due));
        jdbc.update("update recurring_tasks set next_due_date=?,updated_at=now() where id=?", Date.valueOf(next), taskId);
        if (inserted == 0) return false;
        jdbc.update("insert into maintenance_ticket_events(ticket_id,actor_id,action,detail) values (?,?,?,?)",
                ticketId, ownerId, "CREATED", "recurring task");
        audit.record(ownerId, "RECURRING_TASK_TICKET_CREATED", "RECURRING_TASK", taskId, "due " + due);
        return true;
    }

    private Map<String, Object> get(UUID ownerId, UUID id) {
        var rows = jdbc.queryForList(OWNER_SELECT + "and t.id=?", ownerId, ownerId, id);
        if (rows.isEmpty()) throw new NotFoundException("recurring task not found");
        return rows.get(0);
    }

    private void requireOwnedCabin(UUID ownerId, UUID cabinId) {
        Boolean owned = jdbc.queryForObject("select exists(select 1 from cabins c join properties p on p.id=c.property_id "
                + "where c.id=? and p.owner_id=?)", Boolean.class, cabinId, ownerId);
        if (!Boolean.TRUE.equals(owned)) throw new NotFoundException("cabin not found");
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
