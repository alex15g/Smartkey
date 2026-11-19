package com.smartkey.ical;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.owner.OwnerAuditService;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.service.ReservationService;
import com.smartkey.reservation.web.CreateReservationRequest;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

//an imported event and a reservation become the same booking only through an explicit owner action
@Service
public class IcalLinkService {

    private static final String EVENT_NOT_FOUND = "iCal event not found";

    private final IcalEventLinkRepository links;
    private final IcalImportFeedRepository feeds;
    private final ReservationService reservations;
    private final OwnerAuditService audit;
    private final Clock clock;

    public IcalLinkService(IcalEventLinkRepository links, IcalImportFeedRepository feeds,
                           ReservationService reservations, OwnerAuditService audit, Clock clock) {
        this.links = links;
        this.feeds = feeds;
        this.reservations = reservations;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<IcalLinkCandidateView> candidates(UUID ownerId, UUID eventId) {
        if (!links.isOwned(eventId, ownerId)) throw new NotFoundException(EVENT_NOT_FOUND);
        return links.candidates(eventId, ownerId);
    }

    //linking again to the same reservation confirms the event's current dates
    @Transactional
    public IcalImportEventView link(UUID ownerId, UUID eventId, UUID reservationId) {
        IcalEventLinkRepository.LinkTarget event = requireEvent(ownerId, eventId);
        Reservation reservation = reservations.getForOwner(reservationId, ownerId);
        requireActive(event);
        if (!reservation.getCabinId().equals(event.cabinId())) {
            throw new BusinessRuleException("the reservation is in another cabin than the imported event");
        }
        if (!reservation.getStatus().blocksDates()) {
            throw new BusinessRuleException("only an active reservation can be linked");
        }
        if (!event.overlaps(reservation.getCheckInAt(), reservation.getCheckOutAt())) {
            throw new BusinessRuleException("the reservation does not overlap the imported event");
        }
        if (event.linkedReservationId() != null && !event.linkedReservationId().equals(reservationId)) {
            throw new ConflictException("the imported event is already linked to another reservation");
        }
        if (links.isLinkedToAnotherEvent(reservationId, eventId)) {
            throw new ConflictException("the reservation is already linked to another imported event");
        }
        links.link(eventId, reservationId, clock.instant());
        feeds.refreshConflict(eventId);
        audit.record(ownerId, "ICAL_EVENT_LINKED", "ICAL_EVENT", eventId, "reservationId=" + reservationId);
        return feeds.findView(eventId).orElseThrow();
    }

    //an event that already left the feed has nothing left to show once it is unlinked
    @Transactional
    public void unlink(UUID ownerId, UUID eventId) {
        IcalEventLinkRepository.LinkTarget event = requireEvent(ownerId, eventId);
        if (event.linkedReservationId() == null) {
            throw new BusinessRuleException("the imported event is not linked");
        }
        if (event.removed()) {
            links.delete(eventId);
        } else {
            links.unlink(eventId);
            feeds.refreshConflict(eventId);
        }
        audit.record(ownerId, "ICAL_EVENT_UNLINKED", "ICAL_EVENT", eventId,
                "reservationId=" + event.linkedReservationId());
    }

    //the new reservation claims the event, so the event does not block it and no duplicate remains
    @Transactional
    public Reservation createClaimingReservation(UUID ownerId, UUID eventId, CreateReservationRequest request) {
        IcalEventLinkRepository.LinkTarget event = requireEvent(ownerId, eventId);
        requireActive(event);
        if (event.linkedReservationId() != null) {
            throw new ConflictException("the imported event is already linked to a reservation");
        }
        if (!request.cabinId().equals(event.cabinId())) {
            throw new BusinessRuleException("the reservation must be in the cabin of the imported event");
        }
        if (!event.overlaps(request.checkIn(), request.checkOut())) {
            throw new BusinessRuleException("the reservation does not overlap the imported event");
        }
        Reservation created = reservations.createClaimingIcalEvent(request.toImportedCommand(), ownerId, eventId);
        links.link(eventId, created.getId(), clock.instant());
        feeds.refreshConflict(eventId);
        audit.record(ownerId, "RESERVATION_CREATED", "RESERVATION", created.getId(), "source=AIRBNB_ICAL");
        audit.record(ownerId, "ICAL_EVENT_LINKED", "ICAL_EVENT", eventId, "reservationId=" + created.getId());
        return created;
    }

    private IcalEventLinkRepository.LinkTarget requireEvent(UUID ownerId, UUID eventId) {
        return links.findOwnedForUpdate(eventId, ownerId).orElseThrow(() -> new NotFoundException(EVENT_NOT_FOUND));
    }

    private void requireActive(IcalEventLinkRepository.LinkTarget event) {
        if (event.removed()) {
            throw new BusinessRuleException("the imported event is no longer in the external calendar");
        }
    }
}
