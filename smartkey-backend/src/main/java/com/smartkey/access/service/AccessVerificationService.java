package com.smartkey.access.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.access.domain.AccessAttempt;
import com.smartkey.access.domain.AccessAttemptRepository;
import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.access.domain.AccessDecision;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.access.domain.AccessOutcome;
import com.smartkey.access.domain.StaffCardDecision;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationGateway;

@Service
public class AccessVerificationService implements AccessGateway {

    private final AccessCodeRepository codes;
    private final AccessAttemptRepository attempts;
    private final CabinGateway cabins;
    private final ReservationGateway reservations;
    private final CodeHasher hasher;
    private final CanonicalDeviceIdentityProvider deviceIdentity;
    private final AccessProperties properties;
    private final Clock clock;
    private final StaffCardService staffCards;

    public AccessVerificationService(AccessCodeRepository codes, AccessAttemptRepository attempts,
                                     CabinGateway cabins, ReservationGateway reservations, CodeHasher hasher,
                                     CanonicalDeviceIdentityProvider deviceIdentity,
                                     AccessProperties properties, Clock clock, StaffCardService staffCards) {
        this.codes = codes;
        this.attempts = attempts;
        this.cabins = cabins;
        this.reservations = reservations;
        this.hasher = hasher;
        this.deviceIdentity = deviceIdentity;
        this.properties = properties;
        this.clock = clock;
        this.staffCards = staffCards;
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

    @Override
    @Transactional
    public StaffCardDecision verifyCard(UUID cabinId, String uid) {
        return staffCards.verify(cabinId, uid);
    }

    @Override
    @Transactional
    public boolean restoreAfterUnlockNotPerformed(UUID accessCodeId, AccessPhase phase) {
        return codes.findByIdForUpdate(accessCodeId).map(code -> code.restore(phase)).orElse(false);
    }

    private AccessDecision decide(UUID cabinId, String code, Instant now) {
        if (isLockedOut(cabinId, now)) {
            return AccessDecision.lockedOut();
        }
        String deviceId = deviceIdentity.requireDeviceIdForCabin(cabinId);
        String hmac = hasher.hash(cabinId, deviceId, code);
        return codes.findActiveByCabinIdAndHmac(cabinId, hmac)
                .map(candidate -> {
                    AccessPhase phase = candidate.phaseForHmac(hmac).orElse(null);
                    ReservationStatus status = reservations.statusForAccess(candidate.getReservationId());
                    if (!permits(status, phase) || !candidate.isUsable(phase, now)) {
                        return AccessDecision.denied();
                    }
                    if (phase == AccessPhase.ARRIVAL) {
                        //the arrival pin is used up when the key leaves the box (check-in), until then it opens again
                        return AccessDecision.granted(phase, candidate.getId());
                    }
                    return codes.findActiveByCabinIdAndHmacForUpdate(cabinId, hmac)
                            .filter(locked -> locked.getReservationId().equals(candidate.getReservationId()))
                            .map(locked -> locked.phaseForHmac(hmac)
                                    .filter(phase::equals)
                                    .filter(lockedPhase -> locked.isUsable(lockedPhase, now))
                                    .map(lockedPhase -> AccessDecision.granted(locked.consume(lockedPhase, now),
                                            locked.getId()))
                                    .orElseGet(AccessDecision::denied))
                            .orElseGet(AccessDecision::denied);
                })
                .orElseGet(AccessDecision::denied);
    }

    private boolean permits(ReservationStatus status, AccessPhase phase) {
        if (phase == null || status == null) {
            return false;
        }
        return switch (status) {
            case CONFIRMED -> phase == AccessPhase.ARRIVAL;
            case CHECKED_IN, OVERDUE -> phase == AccessPhase.DEPARTURE;
            default -> false;
        };
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isLockedOut(UUID cabinId) {
        return isLockedOut(cabinId, clock.instant());
    }

    //the failure that is the max-th within one window starts the lock, it lasts one window from that failure
    //a refused scan during the lock is not a failure, so the lock never extends itself
    private boolean isLockedOut(UUID cabinId, Instant now) {
        int max = properties.maxFailedAttempts();
        Duration window = properties.lockoutWindow();
        List<Instant> latest = attempts.findLatestAttemptTimes(cabinId, AccessOutcome.DENIED, PageRequest.of(0, max));
        if (latest.size() < max) {
            return false;
        }
        Instant newest = latest.get(0);
        Instant oldest = latest.get(max - 1);
        return newest.isAfter(now.minus(window)) && oldest.isAfter(newest.minus(window));
    }
}
