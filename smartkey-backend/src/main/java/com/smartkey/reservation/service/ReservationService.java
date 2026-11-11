package com.smartkey.reservation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.cabin.service.CabinView;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.domain.StayPeriod;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class ReservationService {

    private static final String OVERLAP_MESSAGE = "the cabin is already booked in this period";

    private final ReservationRepository reservations;
    private final CabinGateway cabins;
    private final Clock clock;

    public ReservationService(ReservationRepository reservations, CabinGateway cabins, Clock clock) {
        this.reservations = reservations;
        this.cabins = cabins;
        this.clock = clock;
    }

    @Transactional
    public Reservation create(CreateReservationCommand command) {
        StayPeriod stay = new StayPeriod(command.checkIn(), command.checkOut());

        // lock first, so concurrent requests for this cabin run one by one
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId());

        if (command.guestCount() > cabin.capacity()) {
            throw new BusinessRuleException("too many guests for this cabin");
        }
        if (isTaken(cabin.id(), stay)) {
            throw new ConflictException(OVERLAP_MESSAGE);
        }

        Reservation reservation = Reservation.create(cabin.id(), command.guestName(), command.guestEmail(),
                command.guestCount(), stay, command.source(), clock.instant());
        return saveOrConflict(reservation);
    }

    @Transactional
    public Reservation cancel(UUID id) {
        Reservation reservation = get(id);
        reservation.cancel();
        return reservation;
    }

    @Transactional(readOnly = true)
    public Reservation get(UUID id) {
        return reservations.findById(id)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<Reservation> findInRange(UUID cabinId, Instant from, Instant to) {
        // same validation as a stay: from must be before to
        StayPeriod range = new StayPeriod(from, to);
        return reservations.findInRange(cabinId, range.checkIn(), range.checkOut());
    }

    private boolean isTaken(UUID cabinId, StayPeriod stay) {
        return reservations.countOverlapping(cabinId, stay.checkIn(), stay.checkOut(),
                ReservationStatus.blocking()) > 0;
    }

    // the database constraint is the last line of defence
    private Reservation saveOrConflict(Reservation reservation) {
        try {
            return reservations.saveAndFlush(reservation);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(OVERLAP_MESSAGE);
        }
    }
}
