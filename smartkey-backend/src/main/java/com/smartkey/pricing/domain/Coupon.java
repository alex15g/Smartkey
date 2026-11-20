package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

//a promo code of a property, limited to one cabin when cabinId is set
//usedCount is only changed by the atomic update in the repository
@Entity
@Table(name = "coupons")
public class Coupon {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "property_id", nullable = false, updatable = false)
    private UUID propertyId;

    @Column(name = "cabin_id")
    private UUID cabinId;

    @Column(nullable = false, length = 40)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type", nullable = false, length = 10)
    private CouponType type;

    @Column(name = "discount_value", nullable = false, precision = 10, scale = 2)
    private BigDecimal value;

    @Column(name = "valid_from")
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    @Column(name = "max_uses")
    private Integer maxUses;

    @Column(name = "used_count", nullable = false, insertable = false, updatable = false)
    private int usedCount;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Coupon() {
        //for jpa
    }

    public Coupon(UUID propertyId, Instant now) {
        this.propertyId = propertyId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void apply(UUID cabinId, String code, CouponType type, BigDecimal value, LocalDate validFrom,
                      LocalDate validTo, Integer maxUses, boolean active, Instant now) {
        this.cabinId = cabinId;
        this.code = code;
        this.type = type;
        this.value = value;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.maxUses = maxUses;
        this.active = active;
        this.updatedAt = now;
    }

    //false for a date outside the validity window, a used up coupon or one that is switched off
    public boolean isUsableOn(LocalDate day) {
        boolean started = validFrom == null || !day.isBefore(validFrom);
        boolean notEnded = validTo == null || !day.isAfter(validTo);
        boolean usesLeft = maxUses == null || usedCount < maxUses;
        return active && started && notEnded && usesLeft;
    }

    public CouponTerms toTerms() {
        return new CouponTerms(id, code, type, value);
    }

    public UUID getId() { return id; }
    public UUID getPropertyId() { return propertyId; }
    public UUID getCabinId() { return cabinId; }
    public String getCode() { return code; }
    public CouponType getType() { return type; }
    public BigDecimal getValue() { return value; }
    public LocalDate getValidFrom() { return validFrom; }
    public LocalDate getValidTo() { return validTo; }
    public Integer getMaxUses() { return maxUses; }
    public int getUsedCount() { return usedCount; }
    public boolean isActive() { return active; }
}
