package com.smartkey.messaging.domain;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MessageTemplateRepository {

    private final JdbcTemplate jdbc;

    public MessageTemplateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<MessageTemplateRecord> findAllForOwner(UUID ownerId) {
        return jdbc.query("""
                select id, owner_id, message_type, subject_template, body_template, enabled, created_at, updated_at
                from message_templates where owner_id = ? order by message_type
                """, (rs, row) -> new MessageTemplateRecord(rs.getObject("id", UUID.class),
                rs.getObject("owner_id", UUID.class), MessageType.valueOf(rs.getString("message_type")),
                rs.getString("subject_template"), rs.getString("body_template"), rs.getBoolean("enabled"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()), ownerId);
    }

    public Optional<MessageTemplateRecord> findOwned(UUID id, UUID ownerId) {
        List<MessageTemplateRecord> found = jdbc.query("""
                select id, owner_id, message_type, subject_template, body_template, enabled, created_at, updated_at
                from message_templates where id = ? and owner_id = ?
                """, (rs, row) -> new MessageTemplateRecord(rs.getObject("id", UUID.class),
                rs.getObject("owner_id", UUID.class), MessageType.valueOf(rs.getString("message_type")),
                rs.getString("subject_template"), rs.getString("body_template"), rs.getBoolean("enabled"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()), id, ownerId);
        return found.stream().findFirst();
    }

    public Optional<MessageTemplateRecord> findForOwnerAndType(UUID ownerId, MessageType type) {
        return findAllForOwner(ownerId).stream().filter(template -> template.type() == type).findFirst();
    }

    public boolean existsForOwnerAndType(UUID ownerId, MessageType type) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from message_templates where owner_id = ? and message_type = ?)
                """, Boolean.class, ownerId, type.name()));
    }

    public UUID create(UUID ownerId, MessageType type, String subject, String body, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into message_templates (id, owner_id, message_type, subject_template, body_template,
                                               enabled, created_at, updated_at)
                values (?, ?, ?, ?, ?, true, ?, ?)
                """, id, ownerId, type.name(), subject, body, Timestamp.from(now), Timestamp.from(now));
        return id;
    }

    public boolean update(UUID id, UUID ownerId, String subject, String body, Instant now) {
        return jdbc.update("""
                update message_templates set subject_template = ?, body_template = ?, updated_at = ?
                where id = ? and owner_id = ?
                """, subject, body, Timestamp.from(now), id, ownerId) == 1;
    }

    public boolean setEnabled(UUID id, UUID ownerId, boolean enabled, Instant now) {
        return jdbc.update("""
                update message_templates set enabled = ?, updated_at = ? where id = ? and owner_id = ?
                """, enabled, Timestamp.from(now), id, ownerId) == 1;
    }
}
