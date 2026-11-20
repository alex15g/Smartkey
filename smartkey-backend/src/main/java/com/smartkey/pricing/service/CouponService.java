package com.smartkey.pricing.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.service.CabinGateway;
import com.smartkey.owner.AuditChanges;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.pricing.domain.Coupon;
import com.smartkey.pricing.domain.CouponRepository;
import com.smartkey.pricing.domain.CouponType;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyRepository;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

//owner side: every method works only on the coupons of the property of the owner
@Service
public class CouponService {

    private final CouponRepository coupons;
    private final PropertyRepository properties;
    private final CabinGateway cabins;
    private final OwnerAuditService audit;
    private final Clock clock;

    public CouponService(CouponRepository coupons, PropertyRepository properties, CabinGateway cabins,
                         OwnerAuditService audit, Clock clock) {
        this.coupons = coupons;
        this.properties = properties;
        this.cabins = cabins;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Coupon> list(UUID ownerId) {
        return coupons.findByPropertyIdOrderByCodeAsc(propertyOf(ownerId).getId());
    }

    @Transactional
    public Coupon create(UUID ownerId, UUID cabinId, String code, CouponType type, BigDecimal value,
                         LocalDate validFrom, LocalDate validTo, Integer maxUses, boolean active) {
        Property property = propertyOf(ownerId);
        requireOwnCabin(cabinId, ownerId);
        validate(type, value, validFrom, validTo);
        Coupon coupon = new Coupon(property.getId(), clock.instant());
        coupon.apply(cabinId, PricingQuoteService.normalizeCode(code), type, value, validFrom, validTo, maxUses,
                active, clock.instant());
        Coupon saved = saveOrConflict(coupon);
        String detail = new AuditChanges()
                .value("code", null, saved.getCode())
                .value("type", null, saved.getType())
                .value("value", null, saved.getValue())
                .value("validFrom", null, saved.getValidFrom())
                .value("validTo", null, saved.getValidTo())
                .value("maxUses", null, saved.getMaxUses())
                .value("cabin", null, cabinId)
                .value("active", null, saved.isActive())
                .toDetail();
        audit.record(ownerId, "COUPON_CREATED", "COUPON", saved.getId(), detail);
        return saved;
    }

    @Transactional
    public Coupon update(UUID ownerId, UUID id, UUID cabinId, String code, CouponType type, BigDecimal value,
                         LocalDate validFrom, LocalDate validTo, Integer maxUses, boolean active) {
        Property property = propertyOf(ownerId);
        Coupon coupon = coupons.findByIdAndPropertyId(id, property.getId())
                .orElseThrow(() -> new NotFoundException("coupon not found: " + id));
        requireOwnCabin(cabinId, ownerId);
        validate(type, value, validFrom, validTo);
        if (maxUses != null && maxUses < coupon.getUsedCount()) {
            throw new BusinessRuleException("the maximum uses cannot be lower than the uses so far");
        }
        String newCode = PricingQuoteService.normalizeCode(code);
        String detail = new AuditChanges()
                .value("code", coupon.getCode(), newCode)
                .value("type", coupon.getType(), type)
                .value("value", coupon.getValue(), value)
                .value("validFrom", coupon.getValidFrom(), validFrom)
                .value("validTo", coupon.getValidTo(), validTo)
                .value("maxUses", coupon.getMaxUses(), maxUses)
                .value("cabin", coupon.getCabinId(), cabinId)
                .value("active", coupon.isActive(), active)
                .toDetail();
        coupon.apply(cabinId, newCode, type, value, validFrom, validTo, maxUses, active, clock.instant());
        saveOrConflict(coupon);
        audit.record(ownerId, "COUPON_UPDATED", "COUPON", id, detail);
        return coupon;
    }

    private void validate(CouponType type, BigDecimal value, LocalDate validFrom, LocalDate validTo) {
        if (type == CouponType.PERCENT && value.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new BusinessRuleException("a percent coupon cannot be more than 100");
        }
        if (validFrom != null && validTo != null && validTo.isBefore(validFrom)) {
            throw new BusinessRuleException("the coupon cannot end before it starts");
        }
    }

    //the unique index of property and code is the last line of defence against a duplicate code
    private Coupon saveOrConflict(Coupon coupon) {
        try {
            return coupons.saveAndFlush(coupon);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("this coupon code already exists");
        }
    }

    private Property propertyOf(UUID ownerId) {
        return properties.findFirstByOwnerIdOrderByCreatedAtAsc(ownerId)
                .orElseThrow(() -> new NotFoundException("property not found for owner"));
    }

    //a missing cabin id means the coupon works for the whole property
    private void requireOwnCabin(UUID cabinId, UUID ownerId) {
        if (cabinId != null) {
            cabins.requireOwnedBy(cabinId, ownerId);
        }
    }
}
