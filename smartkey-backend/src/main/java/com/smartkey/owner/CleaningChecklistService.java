package com.smartkey.owner;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.smartkey.cabin.service.CabinPhotoService.ImageContent;
import com.smartkey.cabin.service.LocalCabinPhotoStorage;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class CleaningChecklistService {

    public static final int MAX_PHOTOS_PER_TASK = 10;

    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;
    private final LocalCabinPhotoStorage storage;

    public CleaningChecklistService(JdbcTemplate jdbc, OwnerAuditService audit, LocalCabinPhotoStorage storage) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.storage = storage;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> template(UUID ownerId, UUID cabinId) {
        requireOwnedCabin(ownerId, cabinId);
        List<String> items = jdbc.queryForList("select label from cabin_checklist_items where cabin_id=? "
                + "order by position", String.class, cabinId);
        Boolean required = jdbc.queryForObject("select checklist_required from cabins where id=?", Boolean.class, cabinId);
        return Map.of("items", items, "required", Boolean.TRUE.equals(required));
    }

    //the template is replaced as a whole; tasks keep the snapshot they already have
    @Transactional
    public Map<String, Object> saveTemplate(UUID ownerId, UUID cabinId, ChecklistTemplateRequest request) {
        requireOwnedCabin(ownerId, cabinId);
        jdbc.update("delete from cabin_checklist_items where cabin_id=?", cabinId);
        int position = 0;
        for (String label : request.items()) {
            jdbc.update("insert into cabin_checklist_items(cabin_id,position,label) values (?,?,?)",
                    cabinId, position++, label.trim());
        }
        jdbc.update("update cabins set checklist_required=? where id=?", request.required(), cabinId);
        audit.record(ownerId, "CHECKLIST_TEMPLATE_UPDATED", "CABIN", cabinId,
                "items=" + request.items().size() + "; required=" + request.required());
        return template(ownerId, cabinId);
    }

    //copies the cabin template to a new task, never overwrites an existing snapshot
    @Transactional
    public void snapshot(UUID reservationId) {
        jdbc.update("insert into cleaning_task_items(task_id,position,label) select t.id,i.position,i.label "
                + "from cleaning_tasks t join cabin_checklist_items i on i.cabin_id=t.cabin_id "
                + "where t.reservation_id=? and not exists (select 1 from cleaning_task_items x where x.task_id=t.id)",
                reservationId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> items(UUID actorId, boolean staff, UUID taskId) {
        requireTask(actorId, staff, taskId);
        return jdbc.queryForList("select id,position,label,done_at is not null as done,done_at as \"doneAt\" "
                + "from cleaning_task_items where task_id=? order by position", taskId);
    }

    @Transactional
    public List<Map<String, Object>> setItem(UUID actorId, boolean staff, UUID taskId, UUID itemId, boolean done) {
        requireTask(actorId, staff, taskId);
        int changed = jdbc.update("update cleaning_task_items set done_at=case when ? then coalesce(done_at,now()) "
                + "else null end, done_by=case when ? then ? else null end where id=? and task_id=?",
                done, done, actorId, itemId, taskId);
        if (changed == 0) throw new NotFoundException("checklist item not found");
        return items(actorId, staff, taskId);
    }

    //called before a task becomes clean; a cabin without the setting or without items never blocks
    public void requireComplete(UUID taskId) {
        Boolean blocked = jdbc.queryForObject("select exists(select 1 from cleaning_tasks t "
                + "join cabins c on c.id=t.cabin_id join cleaning_task_items i on i.task_id=t.id "
                + "where t.id=? and c.checklist_required and i.done_at is null)", Boolean.class, taskId);
        if (Boolean.TRUE.equals(blocked)) throw new ConflictException("the cleaning checklist is not complete");
    }

    @Transactional
    public Map<String, Object> uploadPhoto(UUID actorId, boolean staff, UUID taskId, MultipartFile file) {
        UUID ownerId = requireTask(actorId, staff, taskId);
        jdbc.queryForList("select id from cleaning_tasks where id=? for update", taskId);
        Integer count = jdbc.queryForObject("select count(*) from cleaning_task_photos where task_id=?",
                Integer.class, taskId);
        if (count != null && count >= MAX_PHOTOS_PER_TASK) {
            throw new BusinessRuleException("a cleaning task can have at most " + MAX_PHOTOS_PER_TASK + " photos");
        }
        var stored = storage.store(file);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) storage.delete(stored.storageKey());
            }
        });
        UUID id = UUID.randomUUID();
        jdbc.update("insert into cleaning_task_photos(id,task_id,storage_key,content_type,file_size,uploaded_by) "
                + "values (?,?,?,?,?,?)", id, taskId, stored.storageKey(), stored.contentType(), stored.size(), actorId);
        audit.record(ownerId, "CLEANING_PHOTO_ADDED", "CLEANING_TASK", taskId, staff ? "added by staff" : "added by owner");
        return photoView(staff, taskId, id, stored.contentType(), stored.size());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> photos(UUID actorId, boolean staff, UUID taskId) {
        requireTask(actorId, staff, taskId);
        List<Map<String, Object>> views = new ArrayList<>();
        jdbc.query("select id,content_type,file_size from cleaning_task_photos where task_id=? order by created_at,id",
                result -> {
                    views.add(photoView(staff, taskId, result.getObject("id", UUID.class),
                            result.getString("content_type"), result.getLong("file_size")));
                }, taskId);
        return views;
    }

    @Transactional(readOnly = true)
    public ImageContent photo(UUID actorId, boolean staff, UUID taskId, UUID photoId) {
        requireTask(actorId, staff, taskId);
        List<Map<String, Object>> rows = jdbc.queryForList("select storage_key,content_type from cleaning_task_photos "
                + "where id=? and task_id=?", photoId, taskId);
        if (rows.isEmpty()) throw new NotFoundException("image not found");
        return new ImageContent((String) rows.get(0).get("content_type"), storage.read((String) rows.get(0).get("storage_key")));
    }

    //only the owner removes a photo, the file is deleted after the commit
    @Transactional
    public void deletePhoto(UUID ownerId, UUID taskId, UUID photoId) {
        requireTask(ownerId, false, taskId);
        List<String> keys = jdbc.queryForList("select storage_key from cleaning_task_photos where id=? and task_id=?",
                String.class, photoId, taskId);
        if (keys.isEmpty()) throw new NotFoundException("image not found");
        jdbc.update("delete from cleaning_task_photos where id=?", photoId);
        audit.record(ownerId, "CLEANING_PHOTO_DELETED", "CLEANING_TASK", taskId, null);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() { storage.delete(keys.get(0)); }
        });
    }

    //a task of another owner, or outside the staff grant, is reported as missing
    private UUID requireTask(UUID actorId, boolean staff, UUID taskId) {
        List<UUID> owners = staff
                ? jdbc.queryForList("select g.owner_id from cleaning_tasks t join owner_staff_grants g "
                        + "on g.cabin_id=t.cabin_id and g.permission='CLEANING' where t.id=? and g.staff_user_id=?",
                        UUID.class, taskId, actorId)
                : jdbc.queryForList("select p.owner_id from cleaning_tasks t join cabins c on c.id=t.cabin_id "
                        + "join properties p on p.id=c.property_id where t.id=? and p.owner_id=?",
                        UUID.class, taskId, actorId);
        if (owners.isEmpty()) throw new NotFoundException("cleaning task not found");
        return owners.get(0);
    }

    private void requireOwnedCabin(UUID ownerId, UUID cabinId) {
        Boolean owned = jdbc.queryForObject("select exists(select 1 from cabins c join properties p on p.id=c.property_id "
                + "where c.id=? and p.owner_id=?)", Boolean.class, cabinId, ownerId);
        if (!Boolean.TRUE.equals(owned)) throw new NotFoundException("cabin not found");
    }

    private Map<String, Object> photoView(boolean staff, UUID taskId, UUID photoId, String type, long size) {
        String base = staff ? "/api/staff/cleaning/tasks/" : "/api/cleaning/tasks/";
        return Map.of("id", photoId, "url", base + taskId + "/photos/" + photoId, "contentType", type, "size", size);
    }
}
