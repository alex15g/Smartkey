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
    private final AccessProperties properties;
    private final Clock clock;

    public AccessCodeService(AccessCodeRepository codes, ReservationGateway reservations, CabinGateway cabins,
                             CodeGenerator generator, CodeHasher hasher, AccessProperties properties, Clock clock) {
        this.codes = codes;
        this.reservations = reservations;
        this.cabins = cabins;
        this.generator = generator;
        this.hasher = hasher;
        this.properties = properties;
        this.clock = clock;
    }

    //one code for the whole stay: it opens once at arrival and once at departure
    //issuing again replaces the previous code of the reservation
    @Transactional
    public IssuedCode issue(UUID reservationId, UUID ownerId) {
        ReservationView reservation = reservations.viewForOwner(reservationId, ownerId);
        if (reservation.status() != ReservationStatus.CONFIRMED) {
            throw new BusinessRuleException("a code can be issued only for a confirmed reservation");
        }

        //same lock as bookings and scans, keeps the uniqueness check safe
        cabins.lockActive(reservation.cabinId());
        Instant now = clock.instant();
        codes.revokeActiveForReservation(reservation.id(), now);

        AccessWindows windows = AccessWindows.forStay(reservation.checkIn(), reservation.checkOut(),
                properties.departureLead(), properties.departureGrace());
        String code = generateUnique(reservation.cabinId());
        codes.save(new AccessCode(reservation.id(), reservation.cabinId(),
                hasher.hash(reservation.cabinId(), code), windows, now));
        return new IssuedCode(reservation.id(), code, windows);
    }

    private String generateUnique(UUID cabinId) {
        for (int attempt = 0; attempt < MAX_GENERATION_TRIES; attempt++) {
            String code = generator.next();
            boolean taken = codes.existsByCabinIdAndCodeHmacAndDepartureConsumedAtIsNullAndRevokedAtIsNull(
                    cabinId, hasher.hash(cabinId, code));
            if (!taken) {
                return code;
            }
        }
        throw new IllegalStateException("could not generate a free code");
    }
}
