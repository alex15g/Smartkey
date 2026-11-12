package com.smartkey.reservation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.cabin.service.CabinView;
import com.smartkey.pricing.service.PricingGateway;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.domain.StayPeriod;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class ReservationService implements ReservationGateway {

    private static final String OVERLAP_MESSAGE = "the cabin is already booked in this period";
    private static final Set<ReservationStatus> WAITING_FOR_KEY =
            EnumSet.of(ReservationStatus.CHECKED_IN, ReservationStatus.OVERDUE);

    private final ReservationRepository reservations;
    private final CabinGateway cabins;
    private final PricingGateway pricing;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ReservationService(ReservationRepository reservations, CabinGateway cabins,
                              PricingGateway pricing, ApplicationEventPublisher events, Clock clock) {
        this.reservations = reservations;
        this.cabins = cabins;
        this.pricing = pricing;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Reservation create(CreateReservationCommand command) {
        // Public direct-booking submission: the cabin is active, but there is no logged-in owner.
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId());
        return createAfterCabinLock(command, cabin);
    }

    @Transactional
    public Reservation createManualForOwner(CreateReservationCommand command, UUID ownerId) {
        // Owner-portal booking validates ownership and locks the cabin in one query.
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId(), ownerId);
        return createAfterCabinLock(command, cabin);
    }

    private Reservation createAfterCabinLock(CreateReservationCommand command, CabinView cabin) {
        StayPeriod stay = new StayPeriod(command.checkIn(), command.checkOut());
        if (command.guestCount() > cabin.capacity()) {
            throw new BusinessRuleException("too many guests for this cabin");
        }
        if (isTaken(cabin.id(), stay)) {
            throw new ConflictException(OVERLAP_MESSAGE);
        }

        Reservation reservation = Reservation.create(cabin.id(), command.guestName(), command.guestEmail(),
                command.guestCount(), stay, command.source(), clock.instant());
        //price is skipped when the cabin has no pricing yet
        pricing.quote(cabin.id(), command.checkIn(), command.checkOut(), command.guestCount())
                .ifPresent(quote -> reservation.applyPrice(quote.total(), quote.currency()));
        return saveOrConflict(reservation);
    }

    // Legacy service methods remain for existing Step 1 tests and internal workflows.
    // Administrative HTTP endpoints use the owner-scoped variants below.
    @Transactional
    public Reservation cancel(UUID id) {
        return cancelAndNotify(get(id));
    }

    @Transactional
    public Reservation cancelForOwner(UUID id, UUID ownerId) {
        return cancelAndNotify(getForOwner(id, ownerId));
    }

    @Transactional(readOnly = true)
    public Reservation get(UUID id) {
        return reservations.findById(id)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
    }

    @Transactional(readOnly = true)
    public Reservation getForOwner(UUID id, UUID ownerId) {
        return reservations.findOwnedById(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
    }

    @Transactional(readOnly = true)
    public List<Reservation> findInRange(UUID cabinId, Instant from, Instant to) {
        // same validation as a stay: from must be before to
        StayPeriod range = new StayPeriod(from, to);
        return reservations.findInRange(cabinId, range.checkIn(), range.checkOut());
    }

    @Transactional(readOnly = true)
    public List<Reservation> findInRangeForOwner(UUID cabinId, Instant from, Instant to, UUID ownerId) {
        StayPeriod range = new StayPeriod(from, to);
        return reservations.findOwnedInRange(cabinId, ownerId, range.checkIn(), range.checkOut());
    }

    @Transactional
    public Reservation confirmForOwner(UUID id, UUID ownerId) {
        Reservation reservation = getForOwner(id, ownerId);
        reservation.confirm();
        return reservation;
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationView viewForOwner(UUID id, UUID ownerId) {
        Reservation reservation = getForOwner(id, ownerId);
        return new ReservationView(reservation.getId(), reservation.getCabinId(), reservation.getStatus(),
                reservation.getCheckInAt(), reservation.getCheckOutAt());
    }

    @Override
    @Transactional
    public boolean markCheckedIn(UUID cabinId, Instant at) {
        return reservations.findCheckInCandidate(cabinId, at)
                .map(reservation -> {
                    reservation.markCheckedIn();
                    return true;
                })
                .orElse(false);
    }

    @Override
    @Transactional
    public boolean markCheckedOut(UUID cabinId) {
        return reservations.findFirstByCabinIdAndStatusInOrderByCheckInAtDesc(cabinId, WAITING_FOR_KEY)
                .map(reservation -> {
                    reservation.markCheckedOut();
                    return true;
                })
                .orElse(false);
    }

    //checked-in stays that ended before the threshold and still have the key
    @Transactional
    public int markOverdue(Instant threshold) {
        List<Reservation> late = reservations.findByStatusAndCheckOutAtBefore(ReservationStatus.CHECKED_IN, threshold);
        late.forEach(Reservation::markOverdue);
        return late.size();
    }

    //other modules (access codes) react to the event inside the same transaction
    private Reservation cancelAndNotify(Reservation reservation) {
        reservation.cancel();
        events.publishEvent(new ReservationCancelledEvent(reservation.getId(), reservation.getCabinId()));
        return reservation;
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
