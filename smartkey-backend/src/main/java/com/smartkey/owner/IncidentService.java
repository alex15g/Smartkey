package com.smartkey.owner;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class IncidentService {

    private static final List<String> STATUSES = List.of("OPEN", "IN_PROGRESS", "RESOLVED");
    private static final String OWNER_SELECT = "select i.id,i.cabin_id as \"cabinId\",c.name as \"cabinName\", "
            + "i.cleaning_task_id as \"cleaningTaskId\",i.reporter_role as \"reporterRole\",i.title,i.description, "
            + "i.status,i.contact_id as \"contactId\",tc.name as \"contactName\",i.created_at as \"createdAt\", "
            + "i.updated_at as \"updatedAt\",i.resolved_at as \"resolvedAt\" from incidents i "
            + "join cabins c on c.id=i.cabin_id join properties p on p.id=c.property_id "
            + "left join trade_contacts tc on tc.id=i.contact_id where p.owner_id=? ";

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;
    private final TradeContactService contacts;
    private final ApplicationEventPublisher events;

    public IncidentService(JdbcTemplate jdbc, OwnerAuditService audit, TradeContactService contacts,
                           ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.contacts = contacts;
        this.events = events;
    }

    @Transactional
    public Map<String, Object> createByOwner(UUID ownerId, IncidentRequest request) {
        Boolean owned = jdbc.queryForObject("select exists(select 1 from cabins c join properties p on p.id=c.property_id "
                + "where c.id=? and p.owner_id=?)", Boolean.class, request.cabinId(), ownerId);
        if (!Boolean.TRUE.equals(owned)) throw new NotFoundException("cabin not found");
        UUID id = insert(ownerId, "OWNER", request);
        return ownerIncident(ownerId, id);
    }

    @Transactional
    public Map<String, Object> createByStaff(UUID staffId, IncidentRequest request) {
        List<UUID> owners = jdbc.queryForList("select g.owner_id from owner_staff_grants g where g.staff_user_id=? "
                + "and g.cabin_id=? and g.permission='CLEANING'", UUID.class, staffId, request.cabinId());
        if (owners.isEmpty()) throw new NotFoundException("cabin not found");
        UUID id = insert(staffId, "STAFF", request);
        audit.record(owners.get(0), "INCIDENT_CREATED", "INCIDENT", id, "reported by staff");
        events.publishEvent(new IncidentReportedEvent(id));
        return staffIncident(staffId, id);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listForOwner(UUID ownerId, UUID cabinId, String status) {
        String sql = OWNER_SELECT;
        List<Object> args = new ArrayList<>(List.of(ownerId));
        if (cabinId != null) {
            sql += "and i.cabin_id=? ";
            args.add(cabinId);
        }
        if (status != null && !status.isBlank()) {
            if (!STATUSES.contains(status)) throw new BusinessRuleException("unsupported incident status");
            sql += "and i.status=? ";
            args.add(status);
        }
        return jdbc.queryForList(sql + "order by i.updated_at desc, i.id desc", args.toArray());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listForStaff(UUID staffId) {
        return jdbc.queryForList("select i.id,i.cabin_id as \"cabinId\",c.name as \"cabinName\", "
                + "i.cleaning_task_id as \"cleaningTaskId\",i.title,i.description,i.status,i.created_at as \"createdAt\" "
                + "from incidents i join cabins c on c.id=i.cabin_id where i.reported_by=? "
                + "and exists (select 1 from owner_staff_grants g where g.staff_user_id=? and g.cabin_id=i.cabin_id "
                + "and g.permission='CLEANING') order by i.created_at desc, i.id desc", staffId, staffId);
    }

    @Transactional
    public Map<String, Object> update(UUID ownerId, UUID id, IncidentUpdate request) {
        ownerIncident(ownerId, id);
        if (!STATUSES.contains(request.status())) throw new BusinessRuleException("unsupported incident status");
        contacts.requireAssignable(ownerId, request.contactId());
        jdbc.update("update incidents set status=?,contact_id=?,resolved_at=case when ?='RESOLVED' then "
                        + "coalesce(resolved_at,now()) else null end,updated_at=now() where id=?",
                request.status(), request.contactId(), request.status(), id);
        recordEvent(id, ownerId, "UPDATED", "status=" + request.status());
        audit.record(ownerId, "INCIDENT_UPDATED", "INCIDENT", id, "status=" + request.status());
        return ownerIncident(ownerId, id);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(UUID ownerId, UUID id) {
        ownerIncident(ownerId, id);
        return jdbc.queryForList("select id,action,detail,created_at as \"createdAt\" from incident_events "
                + "where incident_id=? order by created_at desc, id desc", id);
    }

    //the reporter keeps the incident even if the grant is revoked later, but only reads it while granted
    private UUID insert(UUID reporterId, String role, IncidentRequest request) {
        if (request.cleaningTaskId() != null) {
            Boolean sameCabin = jdbc.queryForObject("select exists(select 1 from cleaning_tasks where id=? and cabin_id=?)",
                    Boolean.class, request.cleaningTaskId(), request.cabinId());
            if (!Boolean.TRUE.equals(sameCabin)) throw new NotFoundException("cleaning task not found");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into incidents(id,cabin_id,cleaning_task_id,reported_by,reporter_role,title,description) "
                        + "values (?,?,?,?,?,?,?)", id, request.cabinId(), request.cleaningTaskId(), reporterId, role,
                request.title().trim(), blankToNull(request.description()));
        recordEvent(id, reporterId, "CREATED", role);
        if ("OWNER".equals(role)) audit.record(reporterId, "INCIDENT_CREATED", "INCIDENT", id, "reported by owner");
        return id;
    }

    private Map<String, Object> ownerIncident(UUID ownerId, UUID id) {
        var rows = jdbc.queryForList(OWNER_SELECT + "and i.id=?", ownerId, id);
        if (rows.isEmpty()) throw new NotFoundException("incident not found");
        return rows.get(0);
    }

    private Map<String, Object> staffIncident(UUID staffId, UUID id) {
        return listForStaff(staffId).stream().filter(row -> id.equals(row.get("id"))).findFirst()
                .orElseThrow(() -> new NotFoundException("incident not found"));
    }

    private void recordEvent(UUID incidentId, UUID actorId, String action, String detail) {
        jdbc.update("insert into incident_events(incident_id,actor_id,action,detail) values (?,?,?,?)",
                incidentId, actorId, action, detail);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
