package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "cabin_pricing")
public class CabinPricing {

    @Id
    @Column(name = "cabin_id")
    private UUID cabinId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "base_night_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal baseNightPrice;

    @Column(name = "weekend_night_price", precision = 10, scale = 2)
    private BigDecimal weekendNightPrice;

    @Column(name = "cleaning_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal cleaningFee;

    @Column(name = "extra_guest_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal extraGuestFee;

    @Column(name = "included_guests", nullable = false)
    private int includedGuests;

    @Column(name = "min_nights", nullable = false)
    private int minNights;

    @Column(name = "long_stay_nights")
    private Integer longStayNights;

    @Column(name = "long_stay_discount_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal longStayDiscountPercent;

    @Column(name = "last_minute_days")
    private Integer lastMinuteDays;

    @Column(name = "last_minute_discount_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal lastMinuteDiscountPercent = BigDecimal.ZERO;

    @Column(name = "gap_max_nights")
    private Integer gapMaxNights;

    @Column(name = "gap_discount_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal gapDiscountPercent = BigDecimal.ZERO;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CabinPricing() {
        //for jpa
    }

    public CabinPricing(UUID cabinId) {
        this.cabinId = cabinId;
    }

    public void apply(PricingPolicy policy, Instant now) {
        this.currency = policy.currency();
        this.baseNightPrice = policy.baseNightPrice();
        this.weekendNightPrice = policy.weekendNightPrice();
        this.cleaningFee = policy.cleaningFee();
        this.extraGuestFee = policy.extraGuestFee();
        this.includedGuests = policy.includedGuests();
        this.minNights = policy.minNights();
        this.longStayNights = policy.longStayNights();
        this.longStayDiscountPercent = policy.longStayDiscountPercent();
        this.lastMinuteDays = policy.lastMinuteDays();
        this.lastMinuteDiscountPercent = policy.lastMinuteDiscountPercent();
        this.gapMaxNights = policy.gapMaxNights();
        this.gapDiscountPercent = policy.gapDiscountPercent();
        this.updatedAt = now;
    }

    public PricingPolicy toPolicy() {
        return new PricingPolicy(currency, baseNightPrice, weekendNightPrice, cleaningFee, extraGuestFee,
                includedGuests, minNights, longStayNights, longStayDiscountPercent, lastMinuteDays,
                lastMinuteDiscountPercent, gapMaxNights, gapDiscountPercent);
    }

    public UUID getCabinId() {
        return cabinId;
    }
}
