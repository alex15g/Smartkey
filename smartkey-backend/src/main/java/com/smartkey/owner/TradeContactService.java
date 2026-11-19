package com.smartkey.owner;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class TradeContactService {

    private static final String COLUMNS = "id,name,trade,phone,email,notes,active,created_at as \"createdAt\","
            + "updated_at as \"updatedAt\"";

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;

    public TradeContactService(JdbcTemplate jdbc, OwnerAuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID ownerId) {
        return jdbc.queryForList("select " + COLUMNS + " from trade_contacts where owner_id=? "
                + "order by active desc, name, id", ownerId);
    }

    @Transactional
    public Map<String, Object> create(UUID ownerId, TradeContactRequest request) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into trade_contacts(id,owner_id,name,trade,phone,email,notes) values (?,?,?,?,?,?,?)",
                id, ownerId, request.name().trim(), request.trade().trim(), blankToNull(request.phone()),
                blankToNull(request.email()), blankToNull(request.notes()));
        audit.record(ownerId, "TRADE_CONTACT_CREATED", "TRADE_CONTACT", id, request.trade().trim());
        return get(ownerId, id);
    }

    @Transactional
    public Map<String, Object> update(UUID ownerId, UUID id, TradeContactRequest request) {
        int changed = jdbc.update("update trade_contacts set name=?,trade=?,phone=?,email=?,notes=?,updated_at=now() "
                        + "where id=? and owner_id=?", request.name().trim(), request.trade().trim(),
                blankToNull(request.phone()), blankToNull(request.email()), blankToNull(request.notes()), id, ownerId);
        if (changed == 0) throw new NotFoundException("contact not found");
        audit.record(ownerId, "TRADE_CONTACT_UPDATED", "TRADE_CONTACT", id, request.trade().trim());
        return get(ownerId, id);
    }

    //a contact stays in the history of incidents and tickets, so it is only deactivated
    @Transactional
    public void deactivate(UUID ownerId, UUID id) {
        int changed = jdbc.update("update trade_contacts set active=false,updated_at=now() where id=? and owner_id=?",
                id, ownerId);
        if (changed == 0) throw new NotFoundException("contact not found");
        audit.record(ownerId, "TRADE_CONTACT_DEACTIVATED", "TRADE_CONTACT", id, null);
    }

    //null means no contact assigned; another owner's or an inactive contact cannot be assigned
    public void requireAssignable(UUID ownerId, UUID contactId) {
        if (contactId == null) return;
        Boolean active = jdbc.query("select active from trade_contacts where id=? and owner_id=?",
                result -> result.next() ? result.getBoolean(1) : null, contactId, ownerId);
        if (active == null) throw new NotFoundException("contact not found");
        if (!active) throw new BusinessRuleException("the contact is inactive");
    }

    private Map<String, Object> get(UUID ownerId, UUID id) {
        var rows = jdbc.queryForList("select " + COLUMNS + " from trade_contacts where id=? and owner_id=?", id, ownerId);
        if (rows.isEmpty()) throw new NotFoundException("contact not found");
        return rows.get(0);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
