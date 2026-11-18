package com.smartkey.owner;

import java.sql.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.NotFoundException;

@Service
public class ExpenseService {

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;

    public ExpenseService(JdbcTemplate jdbc, OwnerAuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID ownerId, UUID cabinId, Date from, Date to) {
        String sql = "select e.id, e.cabin_id as \"cabinId\", c.name as \"cabinName\", "
                + "e.category, e.description, e.amount, e.currency, e.spent_at as \"spentAt\", e.created_at as \"createdAt\" "
                + "from owner_expenses e join cabins c on c.id = e.cabin_id join properties p on p.id = c.property_id "
                + "where p.owner_id = ? ";
        if (cabinId != null) sql += "and e.cabin_id = ? ";
        sql += "and e.spent_at >= ? and e.spent_at < ? order by e.spent_at desc, e.id desc";
        if (cabinId == null) return jdbc.queryForList(sql, ownerId, from, to);
        return jdbc.queryForList(sql, ownerId, cabinId, from, to);
    }

    @Transactional
    public Map<String, Object> create(UUID ownerId, ExpenseRequest request) {
        Boolean owned = jdbc.queryForObject("select exists (select 1 from cabins c join properties p on p.id = c.property_id "
                + "where c.id = ? and p.owner_id = ?)", Boolean.class, request.cabinId(), ownerId);
        if (Boolean.TRUE.equals(owned)) {
            Map<String, Object> created = jdbc.queryForMap("insert into owner_expenses(cabin_id, created_by, category, description, amount, currency, spent_at) "
                    + "values (?, ?, ?, ?, ?, ?, ?) returning id, cabin_id as \"cabinId\", category, description, amount, currency, "
                    + "spent_at as \"spentAt\", created_at as \"createdAt\"", request.cabinId(), ownerId,
                    request.category().trim(), blankToNull(request.description()), request.amount(), request.currency(),
                    Date.valueOf(request.spentAt()));
            UUID id = (UUID) created.get("id");
            audit.record(ownerId, "EXPENSE_RECORDED", "EXPENSE", id,
                    request.category().trim() + "; " + request.amount() + " " + request.currency());
            return created;
        }
        throw new NotFoundException("cabin not found");
    }

    @Transactional
    public void delete(UUID ownerId, UUID expenseId) {
        int changed = jdbc.update("delete from owner_expenses e using cabins c, properties p "
                        + "where e.id = ? and c.id = e.cabin_id and p.id = c.property_id and p.owner_id = ?",
                expenseId, ownerId);
        if (changed == 0) throw new NotFoundException("expense not found");
        audit.record(ownerId, "EXPENSE_DELETED", "EXPENSE", expenseId, null);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
