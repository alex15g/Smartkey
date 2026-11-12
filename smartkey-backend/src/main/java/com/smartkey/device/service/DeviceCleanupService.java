package com.smartkey.device.service;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.shared.idempotency.IdempotencyService;
import com.smartkey.security.ratelimit.RateLimitService;

//old dedup ids and finished commands are not needed forever
@Service
public class DeviceCleanupService {

    private static final Logger log = LoggerFactory.getLogger(DeviceCleanupService.class);

    private final MessageDeduplicator deduplicator;
    private final DeviceCommandRepository commands;
    private final DeviceProperties properties;
    private final Clock clock;
    private final IdempotencyService idempotency;
    private final RateLimitService rateLimits;

    public DeviceCleanupService(MessageDeduplicator deduplicator, DeviceCommandRepository commands,
                                DeviceProperties properties, Clock clock, IdempotencyService idempotency,
                                RateLimitService rateLimits) {
        this.deduplicator = deduplicator;
        this.commands = commands;
        this.properties = properties;
        this.clock = clock;
        this.idempotency = idempotency;
        this.rateLimits = rateLimits;
    }

    @Transactional
    public void purge() {
        Instant now = clock.instant();
        int messages = deduplicator.purgeOlderThan(now.minus(properties.dedupRetention()));
        int finished = commands.deleteByStatusInAndCreatedAtBefore(CommandStatus.terminal(),
                now.minus(properties.commandRetention()));
        int idempotencyKeys = idempotency.purgeExpired();
        int rateLimitWindows = rateLimits.purgeExpired();
        log.info("cleanup removed {} message ids, {} finished commands, {} idempotency keys and {} rate limits",
                messages, finished, idempotencyKeys, rateLimitWindows);
    }

    @Transactional
    public int purgeExpiredRateLimits() {
        return rateLimits.purgeExpired();
    }
}
