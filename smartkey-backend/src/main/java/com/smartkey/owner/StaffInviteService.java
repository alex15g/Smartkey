package com.smartkey.owner;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.auth.domain.User;
import com.smartkey.auth.domain.UserRepository;
import com.smartkey.auth.domain.UserRole;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class StaffInviteService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final OwnerAuditService audit;
    private final Clock clock;
    private final CleaningChecklistService checklist;
    private final ApplicationEventPublisher events;

    public StaffInviteService(JdbcTemplate jdbc, UserRepository users, PasswordEncoder passwords,
                              OwnerAuditService audit, Clock clock, CleaningChecklistService checklist,
                              ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwords = passwords;
        this.audit = audit;
        this.clock = clock;
        this.checklist = checklist;
        this.events = events;
    }

    @Transactional
    public Map<String, Object> invite(UUID ownerId, StaffInviteRequest request) {
        requireOwnedCabin(ownerId, request.cabinId());
        if (users.existsByEmail(request.email().trim().toLowerCase())) {
            throw new ConflictException("an account already uses this email address");
        }
        byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into owner_staff_invites(id,owner_id,email,cabin_id,permission,token_hash,expires_at) "
                        + "values (?,?,?,?,?,?,?)", id, ownerId, request.email().trim().toLowerCase(), request.cabinId(),
                request.permission(), hash(token), Timestamp.from(clock.instant().plus(Duration.ofDays(7))));
        audit.record(ownerId, "STAFF_INVITE_CREATED", "STAFF_INVITE", id,
                request.permission() + "; cabin=" + request.cabinId());
        return Map.of("id", id, "email", request.email().trim().toLowerCase(), "cabinId", request.cabinId(),
                "permission", request.permission(), "path", "/team/invite/" + token);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(UUID ownerId) {
        List<Map<String, Object>> grants = jdbc.queryForList("select g.id,g.staff_user_id as \"staffUserId\",u.email, "
                + "g.cabin_id as \"cabinId\",c.name as \"cabinName\",g.permission,g.created_at as \"createdAt\" "
                + "from owner_staff_grants g join users u on u.id=g.staff_user_id join cabins c on c.id=g.cabin_id "
                + "where g.owner_id=? order by u.email,c.name,g.permission", ownerId);
        List<Map<String, Object>> invites = jdbc.queryForList("select i.id,i.email,i.cabin_id as \"cabinId\",c.name as \"cabinName\", "
                + "i.permission,i.expires_at as \"expiresAt\",i.created_at as \"createdAt\" from owner_staff_invites i "
                + "join cabins c on c.id=i.cabin_id where i.owner_id=? and i.accepted_at is null and i.expires_at>now() "
                + "order by i.created_at desc", ownerId);
        return Map.of("grants", grants, "invitations", invites);
    }

    @Transactional
    public void revokeGrant(UUID ownerId, UUID grantId) {
        int changed = jdbc.update("delete from owner_staff_grants where id=? and owner_id=?", grantId, ownerId);
        if (changed == 0) throw new NotFoundException("staff grant not found");
        audit.record(ownerId, "STAFF_GRANT_REVOKED", "STAFF_GRANT", grantId, null);
    }

    @Transactional
    public void revokeInvitation(UUID ownerId, UUID invitationId) {
        int changed = jdbc.update("delete from owner_staff_invites where id=? and owner_id=? and accepted_at is null",
                invitationId, ownerId);
        if (changed == 0) throw new NotFoundException("pending staff invitation not found");
        audit.record(ownerId, "STAFF_INVITE_REVOKED", "STAFF_INVITE", invitationId, null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> inviteInfo(String token) {
        Map<String, Object> invite = jdbc.query("select i.email,i.permission,c.name as \"cabinName\" "
                        + "from owner_staff_invites i join cabins c on c.id=i.cabin_id "
                        + "where i.token_hash=? and i.accepted_at is null and i.expires_at>now()",
                result -> result.next() ? Map.of("email", result.getString("email"),
                        "permission", result.getString("permission"), "cabinName", result.getString("cabinName")) : null,
                hash(token));
        if (invite == null) throw new NotFoundException("invitation not found or expired");
        return invite;
    }

    @Transactional
    public void accept(String token, String rawPassword) {
        Map<String, Object> invite = jdbc.query("select id,owner_id,email,cabin_id,permission from owner_staff_invites "
                        + "where token_hash=? and accepted_at is null and expires_at>now() for update",
                result -> result.next() ? Map.of("id", result.getObject("id"), "ownerId", result.getObject("owner_id"),
                        "email", result.getString("email"), "cabinId", result.getObject("cabin_id"),
                        "permission", result.getString("permission")) : null, hash(token));
        if (invite == null) throw new NotFoundException("invitation not found or expired");
        String email = (String) invite.get("email");
        if (users.existsByEmail(email)) throw new ConflictException("an account already uses this email address");
        User staff = users.saveAndFlush(new User(email, passwords.encode(rawPassword), UserRole.STAFF, clock.instant(), true));
        UUID ownerId = (UUID) invite.get("ownerId");
        UUID cabinId = (UUID) invite.get("cabinId");
        jdbc.update("insert into owner_staff_grants(owner_id,staff_user_id,cabin_id,permission) values (?,?,?,?)",
                ownerId, staff.getId(), cabinId, invite.get("permission"));
        jdbc.update("update owner_staff_invites set accepted_at=? where id=?", Timestamp.from(clock.instant()), invite.get("id"));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> staffCleaningTasks(UUID staffId, InstantRange range) {
        return jdbc.queryForList("select t.id,t.cabin_id as \"cabinId\",c.name as \"cabinName\",t.status, "
                + "t.scheduled_at as \"scheduledAt\" from cleaning_tasks t join cabins c on c.id=t.cabin_id "
                + "join owner_staff_grants g on g.cabin_id=c.id and g.permission='CLEANING' "
                + "where g.staff_user_id=? and t.scheduled_at>=? and t.scheduled_at<? order by t.scheduled_at,t.id",
                staffId, Timestamp.from(range.from()), Timestamp.from(range.to()));
    }

    @Transactional
    public Map<String, Object> updateStaffCleaningTask(UUID staffId, UUID taskId, String status) {
        if (!List.of("IN_PROGRESS", "CLEAN").contains(status)) throw new ConflictException("unsupported cleaning task status");
        if ("CLEAN".equals(status)) {
            //the access check comes first, so a task outside the grant stays a 404
            checklist.items(staffId, true, taskId);
            checklist.requireComplete(taskId);
        }
        int changed = jdbc.update("update cleaning_tasks t set status=?, started_at=case when ?='IN_PROGRESS' then coalesce(started_at,now()) else started_at end, "
                        + "completed_at=case when ?='CLEAN' then now() else completed_at end, updated_at=now() from owner_staff_grants g "
                        + "where t.id=? and g.cabin_id=t.cabin_id and g.staff_user_id=? and g.permission='CLEANING'",
                status, status, status, taskId, staffId);
        if (changed == 0) throw new NotFoundException("cleaning task not found");
        if ("CLEAN".equals(status)) events.publishEvent(new CleaningTaskCompletedEvent(taskId));
        return jdbc.queryForMap("select t.id,c.name as \"cabinName\",t.status,t.scheduled_at as \"scheduledAt\" "
                + "from cleaning_tasks t join cabins c on c.id=t.cabin_id where t.id=?", taskId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> staffReservations(UUID staffId, InstantRange range) {
        return jdbc.queryForList("select r.id,r.cabin_id as \"cabinId\",c.name as \"cabinName\",r.guest_name as \"guestName\", "
                + "r.guest_count as \"guestCount\",r.check_in_at as \"checkIn\",r.check_out_at as \"checkOut\",r.status,r.source "
                + "from reservations r join cabins c on c.id=r.cabin_id join owner_staff_grants g on g.cabin_id=c.id "
                + "and g.permission='RESERVATIONS' where g.staff_user_id=? and r.check_in_at<? and r.check_out_at>? "
                + "order by r.check_in_at,r.id", staffId, Timestamp.from(range.to()), Timestamp.from(range.from()));
    }

    private void requireOwnedCabin(UUID ownerId, UUID cabinId) {
        Boolean owned = jdbc.queryForObject("select exists(select 1 from cabins c join properties p on p.id=c.property_id "
                + "where c.id=? and p.owner_id=?)", Boolean.class, cabinId, ownerId);
        if (!Boolean.TRUE.equals(owned)) throw new NotFoundException("cabin not found");
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public record InstantRange(java.time.Instant from, java.time.Instant to) {
        public InstantRange {
            if (!from.isBefore(to)) throw new IllegalArgumentException("from must be before to");
        }
    }
}
