package com.smartkey.access.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.ApplicationEventPublisher;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.access.domain.AccessCode;
import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.access.domain.AccessWindows;
import com.smartkey.access.service.AccessCodeState.PhaseState;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationGateway;
import com.smartkey.reservation.service.ReservationProperties;
import com.smartkey.reservation.service.ReservationView;
import com.smartkey.shared.error.BusinessRuleException;

@Service
public class AccessCodeService {

    private static final int MAX_GENERATION_TRIES = 10;

    private final AccessCodeRepository codes;
    private final ReservationGateway reservations;
    private final CabinGateway cabins;
    private final CodeGenerator generator;
    private final CodeHasher hasher;
    private final CanonicalDeviceIdentityProvider deviceIdentity;
    private final AccessProperties properties;
    private final ReservationProperties reservationProperties;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public AccessCodeService(AccessCodeRepository codes, ReservationGateway reservations, CabinGateway cabins,
                             CodeGenerator generator, CodeHasher hasher, CanonicalDeviceIdentityProvider deviceIdentity,
                             AccessProperties properties, ReservationProperties reservationProperties, Clock clock,
                             ApplicationEventPublisher events) {
        this.reservationProperties = reservationProperties;
        this.codes = codes;
        this.reservations = reservations;
        this.cabins = cabins;
        this.generator = generator;
        this.hasher = hasher;
        this.deviceIdentity = deviceIdentity;
        this.properties = properties;
        this.clock = clock;
        this.events = events;
    }

    //one arrival code and one departure code, each usable once in its own window
    //issuing again replaces the previous code of the reservation
    @Transactional
    public IssuedCode issue(UUID reservationId, UUID ownerId) {
        UUID cabinId = reservations.cabinIdForOwner(reservationId, ownerId);
        cabins.lockActive(cabinId);
        ReservationView reservation = reservations.viewForOwnerForUpdate(reservationId, ownerId);
        IssuedCode issued = issueLocked(reservation);
        if (issued.arrivalCode() != null) {
            events.publishEvent(new AccessCodesIssuedEvent(reservationId, issued.arrivalCode(), issued.departureCode()));
        }
        return issued;
    }

    @Transactional(readOnly = true)
    public AccessCodeState stateFor(UUID reservationId, UUID ownerId) {
        ReservationView reservation = reservations.viewForOwner(reservationId, ownerId);
        AccessCode code = codes.findFirstByReservationIdAndRevokedAtIsNullOrderByCreatedAtDesc(reservationId)
                .orElse(null);
        if (code == null) {
            return AccessCodeState.notIssued(reservationId);
        }
        Instant now = clock.instant();
        AccessWindows windows = code.windows();
        PhaseState arrival = phaseState(code.getArrivalCodeHmac(), code.getArrivalConsumedAt(),
                windows.arrivalUntil(), now);
        PhaseState departure = phaseState(code.getDepartureCodeHmac(), code.getDepartureConsumedAt(),
                windows.departureUntil(), now);
        boolean needsAccess = reservation.status() == ReservationStatus.CONFIRMED
                || reservation.status() == ReservationStatus.CHECKED_IN
                || reservation.status() == ReservationStatus.OVERDUE;
        boolean arrivalNeeded = reservation.status() == ReservationStatus.CONFIRMED;
        boolean valid = needsAccess && departure == PhaseState.ACTIVE
                && (!arrivalNeeded || arrival == PhaseState.ACTIVE);
        return new AccessCodeState(reservationId, true, valid, code.getCreatedAt(), arrival, departure, windows);
    }

    private PhaseState phaseState(String hmac, Instant consumedAt, Instant until, Instant now) {
        if (hmac == null) {
            return PhaseState.NONE;
        }
        if (consumedAt != null) {
            return PhaseState.USED;
        }
        return now.isBefore(until) ? PhaseState.ACTIVE : PhaseState.EXPIRED;
    }

    @Transactional
    public IssuedCode issueForGuestDelivery(UUID reservationId) {
        UUID cabinId = reservations.cabinId(reservationId);
        cabins.lockActive(cabinId);
        ReservationView reservation = reservations.viewForMessagingForUpdate(reservationId);
        if (reservation.status() != ReservationStatus.CONFIRMED) {
            throw new BusinessRuleException("both access codes can be generated only for a confirmed reservation");
        }
        return issueLocked(reservation);
    }

    private IssuedCode issueLocked(ReservationView reservation) {
        if (reservation.status() != ReservationStatus.CONFIRMED
                && reservation.status() != ReservationStatus.CHECKED_IN
                && reservation.status() != ReservationStatus.OVERDUE) {
            throw new BusinessRuleException("a code can be issued only while the reservation still needs access");
        }

        Instant now = clock.instant();
        AccessWindows windows = AccessWindows.forStay(reservation.checkIn(), reservation.checkOut(),
                properties.departureLead(), reservationProperties.departureGrace());
        boolean arrivalAllowed = reservation.status() == ReservationStatus.CONFIRMED;
        if (arrivalAllowed && !now.isBefore(windows.arrivalUntil())) {
            throw new BusinessRuleException("the arrival access window has expired");
        }
        if (!arrivalAllowed && !now.isBefore(windows.departureUntil())) {
            throw new BusinessRuleException("the departure access window has expired");
        }

        String deviceId = deviceIdentity.requireDeviceIdForCabin(reservation.cabinId());
        String arrivalCode = arrivalAllowed ? generateUnique(reservation.cabinId(), deviceId, null) : null;
        String departureCode = generateUnique(reservation.cabinId(), deviceId, arrivalCode);
        codes.revokeActiveForReservation(reservation.id(), now);
        codes.save(new AccessCode(reservation.id(), reservation.cabinId(),
                arrivalCode == null ? null : hasher.hash(reservation.cabinId(), deviceId, arrivalCode),
                hasher.hash(reservation.cabinId(), deviceId, departureCode), windows, now));
        return new IssuedCode(reservation.id(), arrivalCode, departureCode, windows);
    }

    private String generateUnique(UUID cabinId, String deviceId, String otherCode) {
        for (int attempt = 0; attempt < MAX_GENERATION_TRIES; attempt++) {
            String code = generator.next();
            String hmac = hasher.hash(cabinId, deviceId, code);
            boolean taken = code.equals(otherCode)
                    || codes.existsByCabinIdAndArrivalCodeHmacAndRevokedAtIsNull(cabinId, hmac)
                    || codes.existsByCabinIdAndDepartureCodeHmacAndRevokedAtIsNull(cabinId, hmac);
            if (!taken) {
                return code;
            }
        }
        throw new IllegalStateException("could not generate a free code");
    }
}
