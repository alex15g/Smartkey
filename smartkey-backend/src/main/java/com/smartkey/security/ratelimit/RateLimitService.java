package com.smartkey.security.ratelimit;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.smartkey.access.service.CodeHasher;

@Service
public class RateLimitService {

    private static final String INCREMENT_SQL = """
            insert into rate_limit_windows (scope, subject_hash, window_started_at, request_count, expires_at)
            values (?, ?, ?, 1, ?)
            on conflict (scope, subject_hash) do update set
              window_started_at = case when rate_limit_windows.expires_at <= excluded.window_started_at
                                       then excluded.window_started_at else rate_limit_windows.window_started_at end,
              request_count = case when rate_limit_windows.expires_at <= excluded.window_started_at
                                   then 1 else least(rate_limit_windows.request_count + 1, ?) end,
              expires_at = case when rate_limit_windows.expires_at <= excluded.window_started_at
                                then excluded.expires_at else rate_limit_windows.expires_at end
            returning request_count, expires_at
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final CodeHasher hasher;

    public RateLimitService(JdbcTemplate jdbc, Clock clock, CodeHasher hasher) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.hasher = hasher;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void check(String scope, String subject, int maximum, Duration window) {
        Instant now = clock.instant();
        Instant proposedExpiry = now.plus(window);
        Map<String, Object> result = jdbc.queryForMap(INCREMENT_SQL, scope,
                hasher.hashPrivateIdentifier("rate-limit:" + scope, subject),
                Timestamp.from(now), Timestamp.from(proposedExpiry), maximum + 1);
        int count = ((Number) result.get("request_count")).intValue();
        Object expiry = result.get("expires_at");
        Instant expiresAt = expiry instanceof Timestamp timestamp ? timestamp.toInstant()
                : ((OffsetDateTime) expiry).toInstant();
        if (count > maximum) {
            throw new TooManyRequestsException(Duration.between(now, expiresAt).toSeconds());
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int purgeExpired() {
        return jdbc.update("delete from rate_limit_windows where expires_at <= ?",
                Timestamp.from(clock.instant()));
    }

}
