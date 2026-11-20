package com.smartkey.pricing.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.owner.AuditChanges;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.pricing.domain.CabinExtra;
import com.smartkey.pricing.domain.CabinExtraRepository;
import com.smartkey.pricing.domain.CabinPricingRepository;
import com.smartkey.pricing.domain.ExtraMode;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyRepository;
import com.smartkey.shared.error.NotFoundException;

//owner side: every method works only on the extras of the property of the owner
@Service
public class ExtraService {

    public record PublicExtraView(UUID id, String name, String description, BigDecimal price, ExtraMode mode,
                                  String currency) {
    }

    private final CabinExtraRepository extras;
    private final PropertyRepository properties;
    private final CabinRepository cabins;
    private final CabinPricingRepository pricings;
    private final CabinGateway cabinGateway;
    private final OwnerAuditService audit;
    private final Clock clock;

    public ExtraService(CabinExtraRepository extras, PropertyRepository properties, CabinRepository cabins,
                        CabinPricingRepository pricings, CabinGateway cabinGateway, OwnerAuditService audit,
                        Clock clock) {
        this.extras = extras;
        this.properties = properties;
        this.cabins = cabins;
        this.pricings = pricings;
        this.cabinGateway = cabinGateway;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CabinExtra> list(UUID ownerId) {
        return extras.findByPropertyIdOrderByNameAscIdAsc(propertyOf(ownerId).getId());
    }

    @Transactional
    public CabinExtra create(UUID ownerId, UUID cabinId, String name, String description, BigDecimal price,
                             ExtraMode mode, boolean active) {
        Property property = propertyOf(ownerId);
        requireOwnCabin(cabinId, ownerId);
        CabinExtra extra = new CabinExtra(property.getId(), clock.instant());
        extra.apply(cabinId, name.trim(), clean(description), price, mode, active, clock.instant());
        CabinExtra saved = extras.save(extra);
        String detail = new AuditChanges()
                .value("name", null, saved.getName())
                .value("price", null, saved.getPrice())
                .value("mode", null, saved.getMode())
                .value("cabin", null, cabinId)
                .value("active", null, saved.isActive())
                .toDetail();
        audit.record(ownerId, "EXTRA_CREATED", "EXTRA", saved.getId(), detail);
        return saved;
    }

    @Transactional
    public CabinExtra update(UUID ownerId, UUID id, UUID cabinId, String name, String description, BigDecimal price,
                             ExtraMode mode, boolean active) {
        Property property = propertyOf(ownerId);
        CabinExtra extra = extras.findByIdAndPropertyId(id, property.getId())
                .orElseThrow(() -> new NotFoundException("extra not found: " + id));
        requireOwnCabin(cabinId, ownerId);
        String detail = new AuditChanges()
                .value("name", extra.getName(), name.trim())
                .value("price", extra.getPrice(), price)
                .value("mode", extra.getMode(), mode)
                .value("cabin", extra.getCabinId(), cabinId)
                .value("active", extra.isActive(), active)
                .touched("description", extra.getDescription(), clean(description))
                .toDetail();
        extra.apply(cabinId, name.trim(), clean(description), price, mode, active, clock.instant());
        audit.record(ownerId, "EXTRA_UPDATED", "EXTRA", id, detail);
        return extra;
    }

    //the extras a guest can pick for a public cabin, in the currency of its prices
    @Transactional(readOnly = true)
    public List<PublicExtraView> availableForCabin(UUID cabinId) {
        Cabin cabin = cabins.findById(cabinId).orElseThrow(() -> new NotFoundException("cabin not found"));
        if (cabin.getProperty() == null) {
            return List.of();
        }
        String currency = pricings.findById(cabinId).map(pricing -> pricing.toPolicy().currency())
                .orElse(cabin.getProperty().getCurrency());
        return extras.findAvailable(cabin.getProperty().getId(), cabinId).stream()
                .map(extra -> new PublicExtraView(extra.getId(), extra.getName(), extra.getDescription(),
                        extra.getPrice(), extra.getMode(), currency))
                .toList();
    }

    private Property propertyOf(UUID ownerId) {
        return properties.findFirstByOwnerIdOrderByCreatedAtAsc(ownerId)
                .orElseThrow(() -> new NotFoundException("property not found for owner"));
    }

    //a missing cabin id means the extra is offered for the whole property
    private void requireOwnCabin(UUID cabinId, UUID ownerId) {
        if (cabinId != null) {
            cabinGateway.requireOwnedBy(cabinId, ownerId);
        }
    }

    private String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
