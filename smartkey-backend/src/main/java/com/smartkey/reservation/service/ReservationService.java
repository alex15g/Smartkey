package com.smartkey.reservation.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.cabin.service.CabinView;
import com.smartkey.calendar.CalendarBlockGateway;
import com.smartkey.payment.PaymentService;
import com.smartkey.pricing.service.PricingGateway;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.reservation.domain.ReservationSource;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.domain.StayPeriod;
import com.smartkey.reservation.domain.StayTimeKind;
import com.smartkey.reservation.domain.StayTimeRequestRepository;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;
import com.smartkey.shared.idempotency.IdempotencyService;

@Service
public class ReservationService implements ReservationGateway {

    private static final String OVERLAP_MESSAGE = "the cabin is already booked in this period";
    private static final String EXTENSION_CONFLICT_MESSAGE = "the cabin is already booked in the extended period";
    private static final Set<ReservationStatus> WAITING_FOR_KEY =
            EnumSet.of(ReservationStatus.CHECKED_IN, ReservationStatus.OVERDUE);

    private final ReservationRepository reservations;
    private final CabinGateway cabins;
    private final PricingGateway pricing;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final IdempotencyService idempotency;
    private final CalendarBlockGateway calendarBlocks;
    private final PaymentService payments;
    private final StayTimeRequestRepository stayTimeRequests;

    public ReservationService(ReservationRepository reservations, CabinGateway cabins,
                              PricingGateway pricing, ApplicationEventPublisher events, Clock clock,
                              IdempotencyService idempotency, CalendarBlockGateway calendarBlocks,
                              PaymentService payments, StayTimeRequestRepository stayTimeRequests) {
        this.payments = payments;
        this.stayTimeRequests = stayTimeRequests;
        this.reservations = reservations;
        this.cabins = cabins;
        this.pricing = pricing;
        this.events = events;
        this.clock = clock;
        this.idempotency = idempotency;
        this.calendarBlocks = calendarBlocks;
    }

    @Transactional
    public Reservation create(CreateReservationCommand command) {
        // Public direct-booking submission: the cabin is active, but there is no logged-in owner.
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId());
        return createAfterCabinLock(command, cabin);
    }

    @Transactional
    public Reservation create(CreateReservationCommand command, String idempotencyKey, String scope) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return create(command);
        }
        String fingerprint = idempotency.fingerprint(withoutAcceptanceTimestamp(command));
        var previous = idempotency.begin("reservation-create", scope, idempotencyKey, fingerprint);
        if (previous.isPresent()) {
            return get(previous.get());
        }
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId());
        Reservation created = createAfterCabinLock(command, cabin);
        idempotency.complete("reservation-create", scope, idempotencyKey, created.getId());
        return created;
    }

    @Transactional
    public Reservation createManualForOwner(CreateReservationCommand command, UUID ownerId) {
        // Owner-portal booking validates ownership and locks the cabin in one query.
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId(), ownerId);
        return createAfterCabinLock(command, cabin);
    }

    @Transactional
    public Reservation createManualForOwner(CreateReservationCommand command, UUID ownerId,
                                            String idempotencyKey, String scope) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return createManualForOwner(command, ownerId);
        }
        String fingerprint = idempotency.fingerprint(withoutAcceptanceTimestamp(command));
        var previous = idempotency.begin("reservation-create", scope, idempotencyKey, fingerprint);
        if (previous.isPresent()) {
            return get(previous.get());
        }
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId(), ownerId);
        Reservation created = createAfterCabinLock(command, cabin);
        idempotency.complete("reservation-create", scope, idempotencyKey, created.getId());
        return created;
    }

    //the owner claims an imported calendar event, so that event does not block the new reservation
    @Transactional
    public Reservation createClaimingIcalEvent(CreateReservationCommand command, UUID ownerId, UUID icalEventId) {
        CabinView cabin = cabins.requireActiveForBooking(command.cabinId(), ownerId);
        return createAfterCabinLock(command, cabin, icalEventId);
    }

    private Reservation createAfterCabinLock(CreateReservationCommand command, CabinView cabin) {
        return createAfterCabinLock(command, cabin, null);
    }

    private Reservation createAfterCabinLock(CreateReservationCommand command, CabinView cabin, UUID claimedIcalEventId) {
        StayPeriod stay = new StayPeriod(command.checkIn(), command.checkOut());
        if (command.guestCount() > cabin.capacity()) {
            throw new BusinessRuleException("too many guests for this cabin");
        }
        if (isTaken(cabin.id(), stay, claimedIcalEventId)) {
            throw new ConflictException(OVERLAP_MESSAGE);
        }

        Reservation reservation = Reservation.create(cabin.id(), command.guestName(), command.guestEmail(),
                command.guestCount(), stay, command.source(), clock.instant());
        if (command.termsAcceptedAt() != null) {
            reservation.applyPublicBookingDetails(command.estimatedArrivalTime(), command.guestNotes(),
                    command.termsAcceptedAt(), command.termsVersion(), command.termsSnapshot(),
                    command.cancellationVersion(), command.cancellationSnapshot(), command.guestCancellationEnabled(),
                    command.cancellationDeadlineHours(), command.paymentMethod(),
                    command.paymentInstructionsSnapshot());
            if (command.privacyNoticeVersion() != null) {
                reservation.recordPrivacyConsent(command.termsAcceptedAt(), command.privacyNoticeVersion());
            }
        }
        //price is skipped when the cabin has no pricing yet
        var quote = pricing.quote(cabin.id(), command.checkIn(), command.checkOut(), command.guestCount(),
                command.extraIds(), command.couponCode());
        boolean offersChosen = !command.extraIds().isEmpty()
                || (command.couponCode() != null && !command.couponCode().isBlank());
        if (quote.isEmpty() && offersChosen) {
            throw new BusinessRuleException("extras and coupons need a price configured for the cabin");
        }
        quote.ifPresent(priced -> reservation.applyPrice(priced.total(), priced.currency()));
        //the use is counted in this transaction, a failed booking gives it back by rolling back
        quote.filter(priced -> priced.couponId() != null).ifPresent(priced -> {
            pricing.redeemCoupon(priced.couponId(), cabin.id());
            reservation.applyCoupon(priced.couponId(), priced.couponCode(), priced.couponDiscount());
        });
        //the cabin is locked, so the instant booking flag cannot change before the save
        boolean instant = cabin.instantBooking() && isPublicBooking(command);
        if (instant) {
            reservation.confirm();
        }
        Reservation created = saveOrConflict(reservation);
        quote.filter(priced -> !priced.extras().isEmpty()).ifPresent(priced -> pricing.recordExtras(created.getId(), priced));
        events.publishEvent(new ReservationCreatedEvent(created.getId(), created.getCabinId(), created.getStatus()));
        if (created.getStatus() == ReservationStatus.CONFIRMED) {
            events.publishEvent(new ReservationConfirmedEvent(created.getId()));
        }
        if (instant) {
            events.publishEvent(new InstantBookingConfirmedEvent(created.getId()));
        }
        return created;
    }

    //only the guest form accepts the terms, so owner and calendar bookings are never instant
    private boolean isPublicBooking(CreateReservationCommand command) {
        return command.source() == ReservationSource.DIRECT && command.termsAcceptedAt() != null;
    }

    private CreateReservationCommand withoutAcceptanceTimestamp(CreateReservationCommand command) {
        return new CreateReservationCommand(command.cabinId(), command.guestName(), command.guestEmail(),
                command.guestCount(), command.checkIn(), command.checkOut(), command.source(),
                command.estimatedArrivalTime(), command.guestNotes(), null, command.termsVersion(),
                command.termsSnapshot(), command.cancellationVersion(), command.cancellationSnapshot(),
                command.guestCancellationEnabled(), command.cancellationDeadlineHours(), command.paymentMethod(),
                command.paymentInstructionsSnapshot(), command.privacyNoticeVersion(), command.extraIds(),
                command.couponCode());
    }

    // Legacy service methods remain for existing Step 1 tests and internal workflows.
    // Administrative HTTP endpoints use the owner-scoped variants below.
    @Transactional
    public Reservation cancel(UUID id) {
        Reservation candidate = get(id);
        cabins.lockForUpdate(candidate.getCabinId());
        Reservation locked = reservations.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
        return cancelAndNotify(locked);
    }

    @Transactional
    public Reservation cancelForOwner(UUID id, UUID ownerId) {
        return cancelForOwner(id, ownerId, null);
    }

    @Transactional
    public Reservation cancelForOwner(UUID id, UUID ownerId, String reason) {
        Reservation candidate = getForOwner(id, ownerId);
        cabins.lockForUpdate(candidate.getCabinId());
        Reservation locked = reservations.findOwnedByIdForUpdate(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
        return cancelAndNotify(locked, reason);
    }

    @Transactional
    public Reservation rejectForOwner(UUID id, UUID ownerId, String reason) {
        Reservation candidate = getForOwner(id, ownerId);
        cabins.lockForUpdate(candidate.getCabinId());
        Reservation locked = reservations.findOwnedByIdForUpdate(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
        locked.reject(reason);
        reservations.flush();
        events.publishEvent(new ReservationCancelledEvent(locked.getId(), locked.getCabinId()));
        return locked;
    }

    @Transactional
    public Reservation updateOwnerNote(UUID id, UUID ownerId, String note) {
        Reservation reservation = reservations.findOwnedByIdForUpdate(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
        reservation.updateOwnerNote(note == null || note.isBlank() ? null : note.trim());
        return reservation;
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
        Reservation candidate = getForOwner(id, ownerId);
        cabins.lockForUpdate(candidate.getCabinId());
        Reservation reservation = reservations.findOwnedByIdForUpdate(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
        reservation.confirm();
        reservations.flush();
        events.publishEvent(new ReservationConfirmedEvent(reservation.getId()));
        return reservation;
    }

    @Transactional
    public Reservation updateForOwner(UUID id, UUID ownerId, String guestName, String guestEmail,
                                      int guestCount, Instant checkIn, Instant checkOut) {
        Reservation candidate = getForOwner(id, ownerId);
        CabinView cabin = cabins.requireActiveForBooking(candidate.getCabinId(), ownerId);
        Reservation reservation = reservations.findOwnedByIdForUpdate(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
        StayPeriod stay = new StayPeriod(checkIn, checkOut);
        if (guestCount > cabin.capacity()) {
            throw new BusinessRuleException("too many guests for this cabin");
        }
        if (calendarBlocks.hasConflictExcept(candidate.getCabinId(), id, checkIn, checkOut)) {
            throw new ConflictException(OVERLAP_MESSAGE);
        }
        Instant oldCheckIn = reservation.getCheckInAt();
        Instant oldCheckOut = reservation.getCheckOutAt();
        String oldGuestEmail = reservation.getGuestEmail();
        int oldGuestCount = reservation.getGuestCount();
        BigDecimal oldTotal = reservation.getTotalPrice();
        reservation.updateDetails(guestName, guestEmail, guestCount, stay);
        //a price set by the owner stays, an automatic one follows the new stay
        //extras and coupons are not recalculated, the owner changes that price by hand
        boolean hasOffers = reservation.hasCoupon() || pricing.hasExtras(id);
        if (!reservation.isPriceManuallySet() && !hasOffers) {
            var quote = pricing.quote(candidate.getCabinId(), checkIn, checkOut, guestCount);
            payments.applyTotal(ownerId, reservation, quote.map(q -> q.total()).orElse(null),
                    quote.map(q -> q.currency()).orElse(null), false);
        }
        reservations.flush();
        boolean datesChanged = !oldCheckIn.equals(reservation.getCheckInAt())
                || !oldCheckOut.equals(reservation.getCheckOutAt());
        //a pending early or late request refers to the old times
        if (datesChanged) {
            stayTimeRequests.rejectPending(id, "the reservation dates were changed", clock.instant());
        }
        boolean stayChanged = datesChanged
                || oldGuestCount != reservation.getGuestCount()
                || !sameAmount(oldTotal, reservation.getTotalPrice());
        boolean accessChanged = datesChanged || !oldGuestEmail.equalsIgnoreCase(reservation.getGuestEmail());
        events.publishEvent(new ReservationUpdatedEvent(reservation.getId(), (int) reservation.getVersion(),
                stayChanged, accessChanged));
        return reservation;
    }

    //the owner gives a checked in guest more days: the check-out moves, the pins and the key stay as they are
    //the price follows the new stay only when it is automatic and has no extras or coupon, like in an edit
    @Transactional
    public ReservationExtension extendForOwner(UUID id, UUID ownerId, int days) {
        Reservation candidate = getForOwner(id, ownerId);
        cabins.lockForUpdate(candidate.getCabinId());
        Reservation reservation = reservations.findOwnedByIdForUpdate(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
        if (reservation.getStatus() != ReservationStatus.CHECKED_IN) {
            throw new BusinessRuleException("only a checked in reservation can be extended");
        }
        //whole days in the property zone, so the local check-out time stays the same across a clock change
        ZoneId zone = ZoneId.of(stayTimeRequests.timezoneOf(id));
        Instant oldCheckOut = reservation.getCheckOutAt();
        Instant newCheckOut = oldCheckOut.atZone(zone).plusDays(days).toInstant();
        if (calendarBlocks.hasConflictExcept(candidate.getCabinId(), id, reservation.getCheckInAt(), newCheckOut)) {
            throw new ConflictException(EXTENSION_CONFLICT_MESSAGE);
        }
        reservation.applyApprovedStayTime(new StayPeriod(reservation.getCheckInAt(), newCheckOut));
        boolean priceRecalculated = false;
        boolean hasOffers = reservation.hasCoupon() || pricing.hasExtras(id);
        if (!reservation.isPriceManuallySet() && !hasOffers) {
            var quote = pricing.quote(candidate.getCabinId(), reservation.getCheckInAt(), newCheckOut,
                    reservation.getGuestCount());
            if (quote.isPresent()) {
                payments.applyTotal(ownerId, reservation, quote.get().total(), quote.get().currency(), false);
                priceRecalculated = true;
            }
        }
        try {
            reservations.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(EXTENSION_CONFLICT_MESSAGE);
        }
        //a pending late check-out request refers to the old time
        stayTimeRequests.rejectPending(id, "the stay was extended", clock.instant());
        events.publishEvent(new ReservationExtendedEvent(id, reservation.getCabinId(), reservation.getCheckInAt(),
                newCheckOut));
        return new ReservationExtension(reservation, priceRecalculated);
    }

    private static boolean sameAmount(BigDecimal first, BigDecimal second) {
        return first == null ? second == null : second != null && first.compareTo(second) == 0;
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationView viewForOwner(UUID id, UUID ownerId) {
        Reservation reservation = getForOwner(id, ownerId);
        return toView(reservation);
    }

    @Override
    @Transactional(readOnly = true)
    public UUID cabinIdForOwner(UUID id, UUID ownerId) {
        return reservations.findCabinIdByOwnedReservation(id, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
    }

    @Override
    @Transactional
    public ReservationView viewForOwnerForUpdate(UUID id, UUID ownerId) {
        return reservations.findOwnedByIdForUpdate(id, ownerId)
                .map(this::toView)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
    }

    @Override
    @Transactional
    public ReservationView viewForMessagingForUpdate(UUID id) {
        return reservations.findByIdForUpdate(id).map(this::toView)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
    }

    @Override
    @Transactional(readOnly = true)
    public UUID cabinId(UUID id) {
        return reservations.findById(id).map(Reservation::getCabinId)
                .orElseThrow(() -> new NotFoundException("reservation not found: " + id));
    }

    private ReservationView toView(Reservation reservation) {
        return new ReservationView(reservation.getId(), reservation.getCabinId(), reservation.getStatus(),
                reservation.getCheckInAt(), reservation.getCheckOutAt());
    }

    @Override
    @Transactional
    public ReservationStatus statusForAccess(UUID reservationId) {
        return reservations.findByIdForUpdate(reservationId)
                .map(Reservation::getStatus)
                .orElse(null);
    }

    @Override
    @Transactional
    public Optional<UUID> lockCheckInCandidate(UUID cabinId, Instant at) {
        return reservations.findCheckInCandidateForUpdate(cabinId, at).map(Reservation::getId);
    }

    @Override
    @Transactional
    public Optional<UUID> lockCheckOutCandidate(UUID cabinId) {
        return reservations.findLatestWaitingForKeyForUpdate(cabinId,
                        WAITING_FOR_KEY.stream().map(Enum::name).toList())
                .map(Reservation::getId);
    }

    @Override
    @Transactional
    public boolean markCheckedInReservation(UUID reservationId) {
        return reservations.findByIdForUpdate(reservationId)
                .filter(reservation -> reservation.getStatus() == ReservationStatus.CONFIRMED)
                .map(reservation -> {
                    reservation.markCheckedIn();
                    stayTimeRequests.rejectPendingOfKind(reservationId, StayTimeKind.EARLY_CHECK_IN,
                            "the guest already checked in", clock.instant());
                    events.publishEvent(new ReservationCheckedInEvent(reservationId));
                    return true;
                }).orElse(false);
    }

    @Transactional
    public boolean markCheckedOutReservation(UUID reservationId) {
        return markCheckedOutReservation(reservationId, clock.instant());
    }

    @Override
    @Transactional
    public boolean markCheckedOutReservation(UUID reservationId, Instant checkedOutAt) {
        return reservations.findByIdForUpdate(reservationId)
                .filter(reservation -> WAITING_FOR_KEY.contains(reservation.getStatus()))
                .map(reservation -> {
                    reservation.markCheckedOut();
                    stayTimeRequests.rejectPending(reservationId, "the stay is over", clock.instant());
                    reservations.flush();
                    events.publishEvent(new ReservationCheckedOutEvent(reservationId, checkedOutAt));
                    return true;
                }).orElse(false);
    }

    @Transactional
    public boolean markCheckedIn(UUID cabinId, Instant at) {
        cabins.lockForUpdate(cabinId);
        return lockCheckInCandidate(cabinId, at).map(this::markCheckedInReservation).orElse(false);
    }

    @Transactional
    public boolean markCheckedOut(UUID cabinId) {
        cabins.lockForUpdate(cabinId);
        return lockCheckOutCandidate(cabinId).map(this::markCheckedOutReservation).orElse(false);
    }

    //checked-in stays whose check-out is at or before the threshold and that still have the key
    //the threshold is now minus the departure grace, so a stay is overdue exactly when its departure pin window ends
    @Transactional
    public int markOverdue(Instant threshold) {
        List<Reservation> late = reservations.lockOverdueBefore(threshold);
        late.forEach(reservation -> {
            reservation.markOverdue();
            events.publishEvent(new ReservationOverdueEvent(reservation.getId(), reservation.getCabinId()));
        });
        return late.size();
    }

    //confirmed stays whose check-out is at or before the threshold never had a check-in
    //the threshold is now minus the departure grace, the same moment the departure pin window ends
    @Transactional
    public int markNoShow(Instant threshold) {
        List<Reservation> missed = reservations.lockNoShowBefore(threshold);
        missed.forEach(reservation -> {
            reservation.markNoShow();
            stayTimeRequests.rejectPending(reservation.getId(), "the guest did not arrive", clock.instant());
            events.publishEvent(new ReservationNoShowEvent(reservation.getId(), reservation.getCabinId()));
        });
        reservations.flush();
        return missed.size();
    }

    //other modules (access codes) react to the event inside the same transaction
    private Reservation cancelAndNotify(Reservation reservation) {
        return cancelAndNotify(reservation, null);
    }

    private Reservation cancelAndNotify(Reservation reservation, String reason) {
        reservation.cancel(reason);
        stayTimeRequests.rejectPending(reservation.getId(), "the reservation was cancelled", clock.instant());
        reservations.flush();
        events.publishEvent(new ReservationCancelledEvent(reservation.getId(), reservation.getCabinId()));
        return reservation;
    }

    private boolean isTaken(UUID cabinId, StayPeriod stay, UUID claimedIcalEventId) {
        if (claimedIcalEventId == null) {
            return calendarBlocks.hasConflict(cabinId, stay.checkIn(), stay.checkOut());
        }
        return calendarBlocks.hasConflictIgnoringIcalEvent(cabinId, claimedIcalEventId, stay.checkIn(), stay.checkOut());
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
