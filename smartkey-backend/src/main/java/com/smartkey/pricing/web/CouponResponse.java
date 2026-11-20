package com.smartkey.pricing.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.smartkey.pricing.domain.Coupon;
import com.smartkey.pricing.domain.CouponType;

public record CouponResponse(UUID id, UUID cabinId, String code, CouponType type, BigDecimal value,
                             LocalDate validFrom, LocalDate validTo, Integer maxUses, int usedCount, boolean active) {

    public static CouponResponse from(Coupon coupon) {
        return new CouponResponse(coupon.getId(), coupon.getCabinId(), coupon.getCode(), coupon.getType(),
                coupon.getValue(), coupon.getValidFrom(), coupon.getValidTo(), coupon.getMaxUses(),
                coupon.getUsedCount(), coupon.isActive());
    }
}
