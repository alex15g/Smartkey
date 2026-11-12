package com.smartkey.shared.idempotency;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.access.service.CodeHasher;

@Service
public class IdempotencyService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final CodeHasher hasher;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock, CodeHasher hasher) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
        this.hasher = hasher;
    }

    public String fingerprint(Object request) {
        try {
            return hasher.hashPrivateIdentifier("idempotency-request", mapper.writeValueAsString(request));
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("request cannot be fingerprinted", ex);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> begin(String operation, String scope, String key, String requestHash) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        if (key.length() < 16 || key.length() > 128) {
            throw new ConflictException("Idempotency-Key must contain 16 to 128 characters");
        }
        Timestamp now = Timestamp.from(clock.instant());
        String scopeHash = hasher.hashPrivateIdentifier("idempotency-scope", scope);
        String keyHash = hasher.hashPrivateIdentifier("idempotency-key", key);
        int inserted = jdbc.update("""
                insert into api_idempotency (operation, scope_hash, idempotency_key_hash, request_hash,
                                             created_at, expires_at)
                values (?, ?, ?, ?, ?, ?)
                on conflict (operation, scope_hash, idempotency_key_hash) do nothing
                """, operation, scopeHash, keyHash, requestHash, now,
                Timestamp.from(clock.instant().plus(Duration.ofHours(24))));
        if (inserted == 1) {
            return Optional.empty();
        }
        Map<String, Object> row = jdbc.queryForMap("""
                select request_hash, resource_id from api_idempotency
                where operation = ? and scope_hash = ? and idempotency_key_hash = ?
                for update
                """, operation, scopeHash, keyHash);
        if (!requestHash.equals(row.get("request_hash"))) {
            throw new ConflictException("Idempotency-Key was already used with a different request");
        }
        Object resourceId = row.get("resource_id");
        if (resourceId == null) {
            throw new ConflictException("the original request is still being processed");
        }
        return Optional.of((UUID) resourceId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(String operation, String scope, String key, UUID resourceId) {
        if (key == null || key.isBlank()) {
            return;
        }
        jdbc.update("""
                update api_idempotency set resource_id = ?
                where operation = ? and scope_hash = ? and idempotency_key_hash = ?
                """, resourceId, operation, hasher.hashPrivateIdentifier("idempotency-scope", scope),
                hasher.hashPrivateIdentifier("idempotency-key", key));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int purgeExpired() {
        return jdbc.update("delete from api_idempotency where expires_at <= ?", Timestamp.from(clock.instant()));
    }

}
