package com.smartkey.cabin.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.owner.AuditChanges;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyRepository;

@Service
public class CabinService implements CabinGateway {

    private final CabinRepository cabins;
    private final PropertyRepository properties;
    private final OwnerAuditService audit;
    private final Clock clock;

    public CabinService(CabinRepository cabins, PropertyRepository properties, OwnerAuditService audit,
                        Clock clock) {
        this.cabins = cabins;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
    }

    // Legacy/test factory retained for Step 1 service tests and pre-owner fixtures.
    // HTTP endpoints never call this method; owner-created cabins must use createForOwner.
    @Transactional
    public Cabin create(String name, String description, int capacity) {
        return cabins.save(new Cabin(name, description, capacity, clock.instant()));
    }

    @Transactional
    public Cabin createForOwner(UUID ownerId, String name, String description, int capacity) {
        Property property = properties.findFirstByOwnerIdOrderByCreatedAtAsc(ownerId)
                .orElseThrow(() -> new NotFoundException("property not found for owner"));
        return cabins.save(new Cabin(property, name, description, capacity, clock.instant()));
    }

    @Transactional
    public Cabin createForOwner(UUID ownerId, String name, String description, int capacity, String houseRules,
                                List<String> facilities, boolean featured) {
        Property property = properties.findFirstByOwnerIdOrderByCreatedAtAsc(ownerId)
                .orElseThrow(() -> new NotFoundException("property not found for owner"));
        Cabin cabin = new Cabin(property, name, description, capacity, clock.instant());
        cabin.updatePublicContent(name, description, capacity, houseRules == null ? "" : houseRules,
                facilities == null ? List.of() : facilities, featured);
        Cabin saved = cabins.save(cabin);
        audit.record(ownerId, "CABIN_CREATED", "CABIN", saved.getId(),
                "name=" + name + " capacity=" + capacity + " featured=" + featured);
        return saved;
    }

    @Transactional
    public Cabin updateForOwner(UUID ownerId, UUID cabinId, String name, String description, int capacity,
                                String houseRules, List<String> facilities, boolean featured,
                                Boolean instantBooking) {
        Cabin cabin = cabins.findByIdAndPropertyOwnerId(cabinId, ownerId)
                .orElseThrow(() -> notFound(cabinId));
        String newRules = houseRules == null ? "" : houseRules;
        List<String> newFacilities = facilities == null ? List.of() : facilities;
        //a missing instant booking value keeps the current setting
        boolean newInstant = instantBooking == null ? cabin.isInstantBooking() : instantBooking;
        //short values show old and new, long text only names the field
        String detail = new AuditChanges()
                .value("name", cabin.getName(), name)
                .value("capacity", cabin.getCapacity(), capacity)
                .value("featured", cabin.isFeatured(), featured)
                .value("instantBooking", cabin.isInstantBooking(), newInstant)
                .touched("description", cabin.getDescription(), description)
                .touched("houseRules", cabin.getHouseRules(), newRules)
                .touched("facilities", cabin.getFacilities(), newFacilities)
                .toDetail();
        cabin.updatePublicContent(name, description, capacity, newRules, newFacilities, featured);
        cabin.changeInstantBooking(newInstant);
        audit.record(ownerId, "CABIN_UPDATED", "CABIN", cabinId, detail);
        return cabin;
    }

    @Transactional(readOnly = true)
    public List<Cabin> findAllForOwner(UUID ownerId) {
        return cabins.findAllByPropertyOwnerIdOrderByCreatedAtDesc(ownerId);
    }

    @Transactional(readOnly = true)
    public Cabin getByIdForOwner(UUID id, UUID ownerId) {
        return cabins.findByIdAndPropertyOwnerId(id, ownerId).orElseThrow(() -> notFound(id));
    }

    @Transactional
    public Cabin deactivateForOwner(UUID id, UUID ownerId) {
        Cabin cabin = cabins.findByIdAndPropertyOwnerId(id, ownerId).orElseThrow(() -> notFound(id));
        boolean wasActive = cabin.isActive();
        cabin.deactivate();
        if (wasActive) {
            audit.record(ownerId, "CABIN_DEACTIVATED", "CABIN", id, "active true -> false");
        }
        return cabin;
    }

    // Internal compatibility method used by the existing Step 1 service test.
    // There is intentionally no unscoped HTTP endpoint for this operation.
    @Transactional
    public Cabin deactivate(UUID id) {
        Cabin cabin = cabins.findById(id).orElseThrow(() -> notFound(id));
        cabin.deactivate();
        return cabin;
    }

    // mandatory: the lock only makes sense inside the caller transaction
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CabinView requireActiveForBooking(UUID cabinId) {
        Cabin cabin = cabins.findByIdForUpdate(cabinId).orElseThrow(() -> notFound(cabinId));
        if (!cabin.isActive()) {
            throw new BusinessRuleException("cabin is not active");
        }
        return new CabinView(cabin.getId(), cabin.getCapacity(), cabin.isInstantBooking());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public CabinView requireActiveForBooking(UUID cabinId, UUID ownerId) {
        Cabin cabin = cabins.findOwnedByIdForUpdate(cabinId, ownerId).orElseThrow(() -> notFound(cabinId));
        if (!cabin.isActive()) {
            throw new BusinessRuleException("cabin is not active");
        }
        return new CabinView(cabin.getId(), cabin.getCapacity(), cabin.isInstantBooking());
    }

    @Override
    @Transactional(readOnly = true)
    public void requireOwnedBy(UUID cabinId, UUID ownerId) {
        cabins.findByIdAndPropertyOwnerId(cabinId, ownerId).orElseThrow(() -> notFound(cabinId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockActive(UUID cabinId) {
        requireActiveForBooking(cabinId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForUpdate(UUID cabinId) {
        cabins.findByIdForUpdate(cabinId).orElseThrow(() -> notFound(cabinId));
    }

    private NotFoundException notFound(UUID id) {
        return new NotFoundException("cabin not found: " + id);
    }
}
