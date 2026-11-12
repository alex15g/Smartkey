package com.smartkey.access.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "access_codes")
public class AccessCode {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Column(name = "cabin_id", nullable = false, updatable = false)
    private UUID cabinId;

    @Column(name = "code_hmac", nullable = false, updatable = false, length = 64)
    private String codeHmac;

    @Column(name = "arrival_from", nullable = false)
    private Instant arrivalFrom;

    @Column(name = "arrival_until", nullable = false)
    private Instant arrivalUntil;

    @Column(name = "departure_from", nullable = false)
    private Instant departureFrom;

    @Column(name = "departure_until", nullable = false)
    private Instant departureUntil;

    @Column(name = "arrival_consumed_at")
    private Instant arrivalConsumedAt;

    @Column(name = "departure_consumed_at")
    private Instant departureConsumedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AccessCode() {
        //for jpa
    }

    public AccessCode(UUID reservationId, UUID cabinId, String codeHmac, AccessWindows windows, Instant createdAt) {
        this.reservationId = reservationId;
        this.cabinId = cabinId;
        this.codeHmac = codeHmac;
        this.arrivalFrom = windows.arrivalFrom();
        this.arrivalUntil = windows.arrivalUntil();
        this.departureFrom = windows.departureFrom();
        this.departureUntil = windows.departureUntil();
        this.createdAt = createdAt;
    }

    //each phase works once, the phase is decided by the time of the scan
    public AccessPhase consume(Instant now) {
        AccessPhase phase = windows()
                .phaseAt(now, arrivalConsumedAt != null, departureConsumedAt != null)
                .orElseThrow(() -> new IllegalStateException("the code is not usable now"));
        if (phase == AccessPhase.ARRIVAL) {
            arrivalConsumedAt = now;
        } else {
            departureConsumedAt = now;
        }
        return phase;
    }

    public AccessWindows windows() {
        return new AccessWindows(arrivalFrom, arrivalUntil, departureFrom, departureUntil);
    }

    public UUID getId() {
        return id;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public UUID getCabinId() {
        return cabinId;
    }

    public Instant getArrivalConsumedAt() {
        return arrivalConsumedAt;
    }

    public Instant getDepartureConsumedAt() {
        return departureConsumedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}
