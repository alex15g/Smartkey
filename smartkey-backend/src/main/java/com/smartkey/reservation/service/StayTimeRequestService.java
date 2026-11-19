package com.smartkey.reservation.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.calendar.CalendarBlockGateway;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.domain.StayPeriod;
import com.smartkey.reservation.domain.StayTimeKind;
import com.smartkey.reservation.domain.StayTimeRequest;
import com.smartkey.reservation.domain.StayTimeRequestRepository;
import com.smartkey.reservation.domain.StayTimeRequestRepository.OwnerRow;
import com.smartkey.reservation.domain.StayTimeRequestStatus;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

//early check-in and late check-out requests: the guest asks, the owner decides
@Service
public class StayTimeRequestService {

    private static final String NOT_FOUND = "stay time request not found";

    private final StayTimeRequestRepository requests;
    private final ReservationRepository reservations;
    private final CabinGateway cabins;
    private final CalendarBlockGateway calendarBlocks;
    private final OwnerAuditService audit;
    private final ApplicationEventPublisher events;
    private final ReservationProperties properties;
    private final Clock clock;

    public StayTimeRequestService(StayTimeRequestRepository requests, ReservationRepository reservations,
                                  CabinGateway cabins, CalendarBlockGateway calendarBlocks, OwnerAuditService audit,
                                  ApplicationEventPublisher events, ReservationProperties properties, Clock clock) {
        this.requests = requests;
        this.reservations = reservations;
        this.cabins = cabins;
        this.calendarBlocks = calendarBlocks;
        this.audit = audit;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
    }

    //early check-in only before arrival, late check-out only before the standard check-out
    public static boolean canRequest(StayTimeKind kind, ReservationStatus status, Instant checkIn, Instant checkOut,
                                     Instant now) {
        return switch (kind) {
            case EARLY_CHECK_IN -> status == ReservationStatus.CONFIRMED && now.isBefore(checkIn);
            case LATE_CHECK_OUT -> (status == ReservationStatus.CONFIRMED || status == ReservationStatus.CHECKED_IN)
                    && now.isBefore(checkOut);
        };
    }

    @Transactional
    public StayTimeRequest createForGuest(UUID reservationId, StayTimeKind kind, LocalTime time, String note) {
        UUID cabinId = reservations.findById(reservationId).map(Reservation::getCabinId)
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        cabins.lockForUpdate(cabinId);
        Reservation reservation = reservations.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        Instant now = clock.instant();
        if (!canRequest(kind, reservation.getStatus(), reservation.getCheckInAt(), reservation.getCheckOutAt(), now)) {
            throw new BusinessRuleException("this request is not possible for the reservation");
        }
        boolean alreadyPending = requests.findByReservation(reservationId).stream()
                .anyMatch(r -> r.kind() == kind && r.status() == StayTimeRequestStatus.PENDING);
        if (alreadyPending) {
            throw new ConflictException("a request of this kind is already waiting for the owner");
        }
        Instant original = kind == StayTimeKind.EARLY_CHECK_IN ? reservation.getCheckInAt()
                : reservation.getCheckOutAt();
        Instant requested = sameDayAt(original, time, ZoneId.of(requests.timezoneOf(reservationId)));
        boolean outward = kind == StayTimeKind.EARLY_CHECK_IN ? requested.isBefore(original)
                : requested.isAfter(original);
        if (!outward) {
            throw new BusinessRuleException(kind == StayTimeKind.EARLY_CHECK_IN
                    ? "the requested time must be before the standard check-in"
                    : "the requested time must be after the standard check-out");
        }
        if (Duration.between(requested, original).abs().compareTo(properties.stayTimeMaxShift()) > 0) {
            throw new BusinessRuleException("the requested time is too far from the standard time");
        }
        StayTimeRequest created = new StayTimeRequest(UUID.randomUUID(), reservationId, kind, requested, original,
                note == null || note.isBlank() ? null : note.trim(), StayTimeRequestStatus.PENDING, null, now, null);
        requests.insert(created);
        events.publishEvent(new StayTimeRequestedEvent(reservationId, created.id(), kind));
        return created;
    }

    @Transactional(readOnly = true)
    public List<StayTimeRequest> listForReservation(UUID reservationId) {
        return requests.findByReservation(reservationId);
    }

    @Transactional(readOnly = true)
    public List<OwnerStayTimeRequestView> listForOwner(UUID ownerId, StayTimeRequestStatus status) {
        return requests.listOwned(ownerId, status, 100).stream().map(this::toOwnerView).toList();
    }

    @Transactional
    public OwnerStayTimeRequestView approve(UUID ownerId, UUID reservationId, UUID requestId) {
        OwnerRow owned = requireOwned(ownerId, reservationId, requestId);
        cabins.lockForUpdate(owned.cabinId());
        StayTimeRequest request = requirePending(requestId);
        Reservation reservation = reservations.findOwnedByIdForUpdate(reservationId, ownerId)
                .orElseThrow(() -> new NotFoundException(NOT_FOUND));
        if (!canRequest(request.kind(), reservation.getStatus(), reservation.getCheckInAt(),
                reservation.getCheckOutAt(), clock.instant())) {
            throw new BusinessRuleException("the reservation no longer accepts this request");
        }
        boolean early = request.kind() == StayTimeKind.EARLY_CHECK_IN;
        boolean outward = early ? request.requestedAt().isBefore(reservation.getCheckInAt())
                : request.requestedAt().isAfter(reservation.getCheckOutAt());
        if (!outward) {
            throw new BusinessRuleException("the requested time no longer extends the stay");
        }
        StayPeriod stay = early ? new StayPeriod(request.requestedAt(), reservation.getCheckOutAt())
                : new StayPeriod(reservation.getCheckInAt(), request.requestedAt());
        if (calendarBlocks.hasConflictExcept(owned.cabinId(), reservationId, stay.checkIn(), stay.checkOut())) {
            throw new ConflictException("the cabin is already booked in the requested period");
        }
        Instant before = early ? reservation.getCheckInAt() : reservation.getCheckOutAt();
        reservation.applyApprovedStayTime(stay);
        try {
            reservations.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("the cabin is already booked in the requested period");
        }
        Instant now = clock.instant();
        requests.markDecided(requestId, StayTimeRequestStatus.APPROVED, null, now);
        audit.record(ownerId, "STAY_TIME_REQUEST_APPROVED", "RESERVATION", reservationId,
                "kind=" + request.kind() + "; from=" + before + "; to=" + request.requestedAt());
        events.publishEvent(new StayTimeDecidedEvent(reservationId, request.kind(), true, request.requestedAt(),
                stay.checkIn(), stay.checkOut()));
        return requests.findOwned(requestId, ownerId).map(this::toOwnerView).orElseThrow();
    }

    @Transactional
    public OwnerStayTimeRequestView reject(UUID ownerId, UUID reservationId, UUID requestId, String reason) {
        OwnerRow owned = requireOwned(ownerId, reservationId, requestId);
        cabins.lockForUpdate(owned.cabinId());
        StayTimeRequest request = requirePending(requestId);
        requests.markDecided(requestId, StayTimeRequestStatus.REJECTED, reason.trim(), clock.instant());
        audit.record(ownerId, "STAY_TIME_REQUEST_REJECTED", "RESERVATION", reservationId,
                "kind=" + request.kind() + "; requested=" + request.requestedAt());
        Reservation reservation = reservations.findById(reservationId).orElseThrow();
        events.publishEvent(new StayTimeDecidedEvent(reservationId, request.kind(), false, request.requestedAt(),
                reservation.getCheckInAt(), reservation.getCheckOutAt()));
        return requests.findOwned(requestId, ownerId).map(this::toOwnerView).orElseThrow();
    }

    private OwnerRow requireOwned(UUID ownerId, UUID reservationId, UUID requestId) {
        return requests.findOwned(requestId, ownerId)
                .filter(row -> row.request().reservationId().equals(reservationId))
                .orElseThrow(() -> new NotFoundException(NOT_FOUND));
    }

    //the row is locked after the cabin, so a decision and a booking never interleave
    private StayTimeRequest requirePending(UUID requestId) {
        StayTimeRequest request = requests.findByIdForUpdate(requestId)
                .orElseThrow(() -> new NotFoundException(NOT_FOUND));
        if (request.status() != StayTimeRequestStatus.PENDING) {
            throw new ConflictException("the request was already decided");
        }
        return request;
    }

    private static Instant sameDayAt(Instant base, LocalTime time, ZoneId zone) {
        return base.atZone(zone).toLocalDate().atTime(time).atZone(zone).toInstant();
    }

    private OwnerStayTimeRequestView toOwnerView(OwnerRow row) {
        StayTimeRequest request = row.request();
        if (request.status() != StayTimeRequestStatus.PENDING) {
            return new OwnerStayTimeRequestView(request, row.cabinId(), row.cabinName(), row.guestName(),
                    row.checkIn(), row.checkOut(), null, false);
        }
        boolean early = request.kind() == StayTimeKind.EARLY_CHECK_IN;
        StayPeriod wanted = early ? new StayPeriod(request.requestedAt(), row.checkOut())
                : new StayPeriod(row.checkIn(), request.requestedAt());
        boolean conflict = calendarBlocks.hasConflictExcept(row.cabinId(), request.reservationId(),
                wanted.checkIn(), wanted.checkOut());
        Instant neighbour = (early
                ? requests.previousStayEnd(row.cabinId(), request.reservationId(), row.checkIn())
                : requests.nextStayStart(row.cabinId(), request.reservationId(), row.checkOut())).orElse(null);
        return new OwnerStayTimeRequestView(request, row.cabinId(), row.cabinName(), row.guestName(),
                row.checkIn(), row.checkOut(), neighbour, conflict);
    }
}
