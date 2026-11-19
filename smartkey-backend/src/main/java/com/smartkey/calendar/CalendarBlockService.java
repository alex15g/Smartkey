package com.smartkey.calendar;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.reservation.domain.StayPeriod;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class CalendarBlockService implements CalendarBlockGateway {

    private final CalendarBlockRepository blocks;
    private final CabinGateway cabins;
    private final OwnerAuditService audit;

    public CalendarBlockService(CalendarBlockRepository blocks, CabinGateway cabins, OwnerAuditService audit) {
        this.blocks = blocks;
        this.cabins = cabins;
        this.audit = audit;
    }

    @Transactional
    public CalendarBlockView create(UUID ownerId, UUID cabinId, Instant from, Instant to, String reason) {
        StayPeriod period = new StayPeriod(from, to);
        cabins.requireActiveForBooking(cabinId, ownerId);
        if (blocks.hasConflict(cabinId, period.checkIn(), period.checkOut())) {
            throw new ConflictException("the selected period is already occupied");
        }
        CalendarBlockView created = blocks.create(cabinId, ownerId, from, to, reason.trim());
        audit.record(ownerId, "CALENDAR_BLOCK_CREATED", "CALENDAR_BLOCK", created.id(),
                "cabin=" + cabinId + " from=" + from + " to=" + to);
        return created;
    }

    @Transactional(readOnly = true)
    public List<CalendarBlockView> list(UUID ownerId, UUID cabinId, Instant from, Instant to) {
        new StayPeriod(from, to);
        if (cabinId != null) cabins.requireOwnedBy(cabinId, ownerId);
        return blocks.findOwned(ownerId, cabinId, from, to);
    }

    @Transactional
    public void delete(UUID ownerId, UUID cabinId, UUID blockId) {
        cabins.requireActiveForBooking(cabinId, ownerId);
        if (!blocks.deleteOwned(ownerId, cabinId, blockId)) throw new NotFoundException("calendar block not found");
        audit.record(ownerId, "CALENDAR_BLOCK_DELETED", "CALENDAR_BLOCK", blockId, "cabin=" + cabinId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasConflict(UUID cabinId, Instant from, Instant to) {
        return blocks.hasConflict(cabinId, from, to);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasConflictExcept(UUID cabinId, UUID reservationId, Instant from, Instant to) {
        return blocks.hasConflictExcept(cabinId, reservationId, from, to);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasConflictIgnoringIcalEvent(UUID cabinId, UUID icalEventId, Instant from, Instant to) {
        return blocks.hasConflictIgnoringIcalEvent(cabinId, icalEventId, from, to);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> findAvailablePublicCabinIds(String slug, Instant checkIn, Instant checkOut, int guests) {
        return blocks.findAvailablePublicCabinIds(slug, checkIn, checkOut, guests);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AvailabilityPeriod> findUnavailablePeriods(UUID cabinId, Instant from, Instant to) {
        return blocks.findUnavailablePeriods(cabinId, from, to);
    }
}
