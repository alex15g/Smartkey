package com.smartkey.access.domain;

import java.time.Instant;
import java.util.Optional;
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

    @Column(name = "arrival_code_hmac", updatable = false, length = 64)
    private String arrivalCodeHmac;

    @Column(name = "departure_code_hmac", updatable = false, length = 64)
    private String departureCodeHmac;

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

    public AccessCode(UUID reservationId, UUID cabinId, String arrivalCodeHmac, String departureCodeHmac,
                      AccessWindows windows, Instant createdAt) {
        this.reservationId = reservationId;
        this.cabinId = cabinId;
        this.arrivalCodeHmac = arrivalCodeHmac;
        this.departureCodeHmac = departureCodeHmac;
        this.arrivalFrom = windows.arrivalFrom();
        this.arrivalUntil = windows.arrivalUntil();
        this.departureFrom = windows.departureFrom();
        this.departureUntil = windows.departureUntil();
        this.createdAt = createdAt;
    }

    public Optional<AccessPhase> phaseForHmac(String hmac) {
        boolean arrival = arrivalCodeHmac != null && arrivalCodeHmac.equals(hmac);
        boolean departure = departureCodeHmac != null && departureCodeHmac.equals(hmac);
        if (arrival == departure) {
            return Optional.empty();
        }
        return Optional.of(arrival ? AccessPhase.ARRIVAL : AccessPhase.DEPARTURE);
    }

    public boolean isUsable(AccessPhase phase, Instant now) {
        if (phase == null || revokedAt != null) {
            return false;
        }
        return switch (phase) {
            case ARRIVAL -> arrivalCodeHmac != null && arrivalConsumedAt == null
                    && inside(now, arrivalFrom, arrivalUntil);
            case DEPARTURE -> departureCodeHmac != null && departureConsumedAt == null
                    && inside(now, departureFrom, departureUntil);
        };
    }

    //each phase works once; the hmac match identifies which phase is consumed
    public AccessPhase consume(AccessPhase phase, Instant now) {
        if (!isUsable(phase, now)) {
            throw new IllegalStateException("the code phase is not usable now");
        }
        if (phase == AccessPhase.ARRIVAL) {
            arrivalConsumedAt = now;
        } else {
            departureConsumedAt = now;
        }
        return phase;
    }

    //the arrival pin is used up by the check-in of the stay, not by the opening of the compartment
    public void useArrivalOnCheckIn(Instant now) {
        if (arrivalCodeHmac != null && arrivalConsumedAt == null) {
            arrivalConsumedAt = now;
        }
    }

    //undoes one consumption, used only when the box proved that the door stayed locked
    public boolean restore(AccessPhase phase) {
        if (revokedAt != null) {
            return false;
        }
        if (phase == AccessPhase.ARRIVAL && arrivalConsumedAt != null) {
            arrivalConsumedAt = null;
            return true;
        }
        if (phase == AccessPhase.DEPARTURE && departureConsumedAt != null) {
            departureConsumedAt = null;
            return true;
        }
        return false;
    }

    //an approved early check-in or late check-out moves the windows, the codes stay the same
    public void adjustWindows(AccessWindows windows) {
        this.arrivalFrom = windows.arrivalFrom();
        this.arrivalUntil = windows.arrivalUntil();
        this.departureFrom = windows.departureFrom();
        this.departureUntil = windows.departureUntil();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    private boolean inside(Instant now, Instant from, Instant until) {
        return !now.isBefore(from) && now.isBefore(until);
    }

    public String getArrivalCodeHmac() {
        return arrivalCodeHmac;
    }

    public String getDepartureCodeHmac() {
        return departureCodeHmac;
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
