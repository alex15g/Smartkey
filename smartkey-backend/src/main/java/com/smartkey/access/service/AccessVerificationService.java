package com.smartkey.access.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.access.domain.AccessAttempt;
import com.smartkey.access.domain.AccessAttemptRepository;
import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.access.domain.AccessDecision;
import com.smartkey.access.domain.AccessOutcome;
import com.smartkey.cabin.service.CabinGateway;

@Service
public class AccessVerificationService implements AccessGateway {

    private final AccessCodeRepository codes;
    private final AccessAttemptRepository attempts;
    private final CabinGateway cabins;
    private final CodeHasher hasher;
    private final AccessProperties properties;
    private final Clock clock;

    public AccessVerificationService(AccessCodeRepository codes, AccessAttemptRepository attempts,
                                     CabinGateway cabins, CodeHasher hasher,
                                     AccessProperties properties, Clock clock) {
        this.codes = codes;
        this.attempts = attempts;
        this.cabins = cabins;
        this.hasher = hasher;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional
    public AccessDecision verify(UUID cabinId, String code) {
        //one scan at a time per cabin, so the failure counter can not be bypassed
        cabins.lockActive(cabinId);
        Instant now = clock.instant();

        AccessDecision decision = decide(cabinId, code, now);
        attempts.save(new AccessAttempt(cabinId, decision, now));
        return decision;
    }

    private AccessDecision decide(UUID cabinId, String code, Instant now) {
        if (isLockedOut(cabinId, now)) {
            return AccessDecision.lockedOut();
        }
        return codes.findUsableForUpdate(cabinId, hasher.hash(cabinId, code), now)
                .map(found -> AccessDecision.granted(found.consume(now)))
                .orElseGet(AccessDecision::denied);
    }

    //too many recent failures, even the right code waits
    private boolean isLockedOut(UUID cabinId, Instant now) {
        Instant since = now.minus(properties.lockoutWindow());
        long failures = attempts.countByCabinIdAndOutcomeAndAttemptedAtAfter(cabinId, AccessOutcome.DENIED, since);
        return failures >= properties.maxFailedAttempts();
    }
}
