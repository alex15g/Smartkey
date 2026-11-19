package com.smartkey.owner;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.NotFoundException;

//owner-written sections of the digital house guide, shown only on the guest reservation page
@Service
public class HouseGuideService {

    private static final String COLUMNS = "s.id, s.cabin_id as \"cabinId\", c.name as \"cabinName\", s.title, s.body, "
            + "s.sort_order as \"sortOrder\", s.updated_at as \"updatedAt\"";

    public record GuestSection(String title, String body) { }

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;

    public HouseGuideService(JdbcTemplate jdbc, OwnerAuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UUID ownerId) {
        UUID propertyId = propertyOf(ownerId);
        return jdbc.queryForList("select " + COLUMNS + " from house_guide_sections s "
                + "left join cabins c on c.id = s.cabin_id where s.property_id = ? "
                + "order by s.cabin_id nulls first, s.sort_order, s.created_at, s.id", propertyId);
    }

    @Transactional
    public Map<String, Object> create(UUID ownerId, HouseGuideRequest request) {
        UUID propertyId = propertyOf(ownerId);
        requireCabinOfProperty(propertyId, request.cabinId());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into house_guide_sections(id, property_id, cabin_id, title, body, sort_order) "
                + "values (?,?,?,?,?,?)", id, propertyId, request.cabinId(), request.title().trim(),
                request.body().trim(), orderOf(request.sortOrder()));
        audit.record(ownerId, "HOUSE_GUIDE_SECTION_CREATED", "HOUSE_GUIDE_SECTION", id, scope(request.cabinId()));
        return get(propertyId, id);
    }

    @Transactional
    public Map<String, Object> update(UUID ownerId, UUID id, HouseGuideRequest request) {
        UUID propertyId = propertyOf(ownerId);
        Map<String, Object> before = get(propertyId, id);
        requireCabinOfProperty(propertyId, request.cabinId());
        jdbc.update("update house_guide_sections set cabin_id=?, title=?, body=?, sort_order=?, updated_at=now() "
                + "where id=? and property_id=?", request.cabinId(), request.title().trim(), request.body().trim(),
                orderOf(request.sortOrder()), id, propertyId);
        //the text is never copied to the audit log, only the field names
        AuditChanges changes = new AuditChanges()
                .touched("scope", before.get("cabinId"), request.cabinId())
                .touched("title", before.get("title"), request.title().trim())
                .touched("body", before.get("body"), request.body().trim())
                .value("sortOrder", before.get("sortOrder"), orderOf(request.sortOrder()));
        audit.record(ownerId, "HOUSE_GUIDE_SECTION_UPDATED", "HOUSE_GUIDE_SECTION", id, changes.toDetail());
        return get(propertyId, id);
    }

    @Transactional
    public void delete(UUID ownerId, UUID id) {
        UUID propertyId = propertyOf(ownerId);
        int removed = jdbc.update("delete from house_guide_sections where id=? and property_id=?", id, propertyId);
        if (removed == 0) throw new NotFoundException("guide section not found");
        audit.record(ownerId, "HOUSE_GUIDE_SECTION_DELETED", "HOUSE_GUIDE_SECTION", id, null);
    }

    //sections of the whole property first, then the ones of the reserved cabin
    @Transactional(readOnly = true)
    public List<GuestSection> forGuest(UUID cabinId) {
        return jdbc.query("select s.title, s.body from house_guide_sections s "
                + "join cabins c on c.property_id = s.property_id where c.id = ? "
                + "and (s.cabin_id is null or s.cabin_id = c.id) "
                + "order by s.cabin_id nulls first, s.sort_order, s.created_at, s.id",
                (rs, row) -> new GuestSection(rs.getString("title"), rs.getString("body")), cabinId);
    }

    private UUID propertyOf(UUID ownerId) {
        List<UUID> ids = jdbc.queryForList("select id from properties where owner_id = ? order by created_at limit 1",
                UUID.class, ownerId);
        if (ids.isEmpty()) throw new NotFoundException("property not found");
        return ids.get(0);
    }

    private void requireCabinOfProperty(UUID propertyId, UUID cabinId) {
        if (cabinId == null) return;
        Integer found = jdbc.queryForObject("select count(*) from cabins where id = ? and property_id = ?",
                Integer.class, cabinId, propertyId);
        if (found == null || found == 0) throw new NotFoundException("cabin not found");
    }

    private Map<String, Object> get(UUID propertyId, UUID id) {
        var rows = jdbc.queryForList("select " + COLUMNS + " from house_guide_sections s "
                + "left join cabins c on c.id = s.cabin_id where s.id = ? and s.property_id = ?", id, propertyId);
        if (rows.isEmpty()) throw new NotFoundException("guide section not found");
        return rows.get(0);
    }

    private static int orderOf(Integer value) {
        return value == null ? 0 : value;
    }

    private static String scope(UUID cabinId) {
        return cabinId == null ? "scope property" : "scope cabin";
    }
}
