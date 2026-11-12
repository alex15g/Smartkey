package com.smartkey.access.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.access.domain.AccessCode;
import com.smartkey.access.domain.AccessCodeRepository;
import com.smartkey.access.domain.AccessWindows;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationGateway;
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
    private final Clock clock;

    public AccessCodeService(AccessCodeRepository codes, ReservationGateway reservations, CabinGateway cabins,
                             CodeGenerator generator, CodeHasher hasher, CanonicalDeviceIdentityProvider deviceIdentity,
                             AccessProperties properties, Clock clock) {
        this.codes = codes;
        this.reservations = reservations;
        this.cabins = cabins;
        this.generator = generator;
        this.hasher = hasher;
        this.deviceIdentity = deviceIdentity;
        this.properties = properties;
        this.clock = clock;
    }

    //one arrival code and one departure code, each usable once in its own window
    //issuing again replaces the previous code of the reservation
    @Transactional
    public IssuedCode issue(UUID reservationId, UUID ownerId) {
        UUID cabinId = reservations.cabinIdForOwner(reservationId, ownerId);
        cabins.lockActive(cabinId);
        ReservationView reservation = reservations.viewForOwnerForUpdate(reservationId, ownerId);
        if (reservation.status() != ReservationStatus.CONFIRMED
                && reservation.status() != ReservationStatus.CHECKED_IN
                && reservation.status() != ReservationStatus.OVERDUE) {
            throw new BusinessRuleException("a code can be issued only while the reservation still needs access");
        }

        Instant now = clock.instant();
        AccessWindows windows = AccessWindows.forStay(reservation.checkIn(), reservation.checkOut(),
                properties.departureLead(), properties.departureGrace());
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
