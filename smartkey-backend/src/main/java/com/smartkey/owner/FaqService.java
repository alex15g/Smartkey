package com.smartkey.owner;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.NotFoundException;

//owner-edited questions and answers shown on the public contact page
@Service
public class FaqService {

    private static final String COLUMNS = "id, question, answer, sort_order as \"sortOrder\", "
            + "updated_at as \"updatedAt\"";

    public record PublicItem(String question, String answer) { }

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;

    public FaqService(JdbcTemplate jdbc, OwnerAuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID ownerId) {
        return jdbc.queryForList("select " + COLUMNS + " from property_faq_items where property_id = ? "
                + "order by sort_order, created_at, id", propertyOf(ownerId));
    }

    @Transactional
    public Map<String, Object> create(UUID ownerId, FaqRequest request) {
        UUID propertyId = propertyOf(ownerId);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into property_faq_items(id, property_id, question, answer, sort_order) values (?,?,?,?,?)",
                id, propertyId, request.question().trim(), request.answer().trim(), orderOf(request.sortOrder()));
        markPropertyChanged(propertyId);
        audit.record(ownerId, "FAQ_ITEM_CREATED", "FAQ_ITEM", id, null);
        return get(propertyId, id);
    }

    @Transactional
    public Map<String, Object> update(UUID ownerId, UUID id, FaqRequest request) {
        UUID propertyId = propertyOf(ownerId);
        Map<String, Object> before = get(propertyId, id);
        jdbc.update("update property_faq_items set question=?, answer=?, sort_order=?, updated_at=now() "
                + "where id=? and property_id=?", request.question().trim(), request.answer().trim(),
                orderOf(request.sortOrder()), id, propertyId);
        markPropertyChanged(propertyId);
        AuditChanges changes = new AuditChanges()
                .touched("question", before.get("question"), request.question().trim())
                .touched("answer", before.get("answer"), request.answer().trim())
                .value("sortOrder", before.get("sortOrder"), orderOf(request.sortOrder()));
        audit.record(ownerId, "FAQ_ITEM_UPDATED", "FAQ_ITEM", id, changes.toDetail());
        return get(propertyId, id);
    }

    @Transactional
    public void delete(UUID ownerId, UUID id) {
        UUID propertyId = propertyOf(ownerId);
        int removed = jdbc.update("delete from property_faq_items where id=? and property_id=?", id, propertyId);
        if (removed == 0) throw new NotFoundException("faq item not found");
        markPropertyChanged(propertyId);
        audit.record(ownerId, "FAQ_ITEM_DELETED", "FAQ_ITEM", id, null);
    }

    @Transactional(readOnly = true)
    public List<PublicItem> forProperty(UUID propertyId) {
        return jdbc.query("select question, answer from property_faq_items where property_id = ? "
                + "order by sort_order, created_at, id",
                (rs, row) -> new PublicItem(rs.getString("question"), rs.getString("answer")), propertyId);
    }

    private UUID propertyOf(UUID ownerId) {
        List<UUID> ids = jdbc.queryForList("select id from properties where owner_id = ? order by created_at limit 1",
                UUID.class, ownerId);
        if (ids.isEmpty()) throw new NotFoundException("property not found");
        return ids.get(0);
    }

    //the public list of properties reports the last change for crawlers
    private void markPropertyChanged(UUID propertyId) {
        jdbc.update("update properties set updated_at = now() where id = ?", propertyId);
    }

    private Map<String, Object> get(UUID propertyId, UUID id) {
        var rows = jdbc.queryForList("select " + COLUMNS + " from property_faq_items where id = ? and property_id = ?",
                id, propertyId);
        if (rows.isEmpty()) throw new NotFoundException("faq item not found");
        return rows.get(0);
    }

    private static int orderOf(Integer value) {
        return value == null ? 0 : value;
    }
}
