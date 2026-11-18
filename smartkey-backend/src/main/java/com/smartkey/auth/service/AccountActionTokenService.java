package com.smartkey.auth.service;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import com.smartkey.auth.service.TokenHashing;

@Service
public class AccountActionTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final Duration verificationTtl;
    private final Duration passwordResetTtl;
    private final String publicBaseUrl;

    public AccountActionTokenService(JdbcTemplate jdbc, ApplicationEventPublisher events, Clock clock,
            @Value("${smartkey.security.email-verification-ttl:PT24H}") Duration verificationTtl,
            @Value("${smartkey.security.password-reset-ttl:PT30M}") Duration passwordResetTtl,
            @Value("${smartkey.messaging.public-base-url:http://localhost:3000}") String publicBaseUrl) {
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
        this.verificationTtl = verificationTtl;
        this.passwordResetTtl = passwordResetTtl;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/$", "");
    }

    @Transactional
    public UUID issue(UUID userId, String email, AccountActionPurpose purpose) {
        Instant now = clock.instant();
        String rawToken = generateToken();
        String tokenHash = TokenHashing.sha256Hex(rawToken);
        jdbc.update("update account_action_tokens set revoked_at = ? where user_id = ? and purpose = ? "
                        + "and consumed_at is null and revoked_at is null",
                Timestamp.from(now), userId, purpose.name());
        UUID messageId = UUID.randomUUID();
        jdbc.update("insert into account_action_tokens (id, user_id, purpose, token_hash, created_at, expires_at) "
                        + "values (?, ?, ?, ?, ?, ?)",
                messageId, userId, purpose.name(), tokenHash, Timestamp.from(now),
                Timestamp.from(now.plus(purpose == AccountActionPurpose.EMAIL_VERIFICATION ? verificationTtl : passwordResetTtl)));
        String path = purpose == AccountActionPurpose.EMAIL_VERIFICATION ? "/auth/verify" : "/auth/reset-password";
        events.publishEvent(new AccountActionEmailRequested(messageId, email, purpose,
                publicBaseUrl + path + "?token=" + rawToken));
        return messageId;
    }

    @Transactional
    public UUID consume(String rawToken, AccountActionPurpose purpose) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 128) {
            throw invalidToken();
        }
        Instant now = clock.instant();
        List<UUID> userIds = jdbc.query("update account_action_tokens set consumed_at = ? "
                        + "where token_hash = ? and purpose = ? and consumed_at is null and revoked_at is null "
                        + "and expires_at > ? returning user_id",
                (row, index) -> row.getObject(1, UUID.class), Timestamp.from(now), TokenHashing.sha256Hex(rawToken),
                purpose.name(), Timestamp.from(now));
        if (userIds.isEmpty()) throw invalidToken();
        return userIds.getFirst();
    }

    private String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "The account action link is invalid or expired");
    }
}
