package com.smartkey.pricing.domain;

import java.math.BigDecimal;
import java.util.UUID;

//a coupon that was already checked for the property, the cabin, the dates and the uses left
public record CouponTerms(UUID id, String code, CouponType type, BigDecimal value) {
}
