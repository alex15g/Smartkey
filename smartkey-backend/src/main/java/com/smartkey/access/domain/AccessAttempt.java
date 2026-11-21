package com.smartkey.access.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "access_attempts")
public class AccessAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "cabin_id", nullable = false, updatable = false)
    private UUID cabinId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccessOutcome outcome;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private AccessPhase phase;

    @Column(name = "attempted_at", nullable = false, updatable = false)
    private Instant attemptedAt;

    //offline attempts come from the box log after a reconnect, they never feed the online lockout
    @Column(nullable = false, updatable = false, length = 10)
    private String source = "ONLINE";

    @Column(name = "offline_code_id", updatable = false)
    private UUID offlineCodeId;

    @Column(name = "staff_card_id", updatable = false)
    private UUID staffCardId;

    protected AccessAttempt() {
        //for jpa
    }

    public static AccessAttempt offlineGranted(UUID cabinId, UUID offlineCodeId, Instant attemptedAt) {
        AccessAttempt attempt = new AccessAttempt(cabinId, AccessDecision.granted(null, null), attemptedAt);
        attempt.source = "OFFLINE";
        attempt.offlineCodeId = offlineCodeId;
        return attempt;
    }

    //only accepted taps are written: a refused tap must never feed the lockout of the guests
    public static AccessAttempt staffCardGranted(UUID cabinId, UUID staffCardId, Instant attemptedAt) {
        AccessAttempt attempt = new AccessAttempt(cabinId, AccessDecision.granted(null, null), attemptedAt);
        attempt.source = "RFID";
        attempt.staffCardId = staffCardId;
        return attempt;
    }

    public AccessAttempt(UUID cabinId, AccessDecision decision, Instant attemptedAt) {
        this.cabinId = cabinId;
        this.outcome = decision.outcome();
        this.phase = decision.phase();
        this.attemptedAt = attemptedAt;
    }

    public AccessOutcome getOutcome() {
        return outcome;
    }

    public AccessPhase getPhase() {
        return phase;
    }
}
