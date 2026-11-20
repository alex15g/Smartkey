package com.smartkey.pricing.domain;

import java.time.LocalDate;
import java.util.List;

//facts about the request that are not part of the cabin rules
//today is the current date in the property timezone, null switches the last-minute rule off
//fillsGap is true when other stays or blocks touch both ends of the requested period
//extras and coupon are the guest choices, the coupon is null when none was given
public record PricingContext(LocalDate today, boolean fillsGap, List<ExtraOption> extras, CouponTerms coupon) {

    public static final PricingContext NONE = new PricingContext(null, false);

    public PricingContext(LocalDate today, boolean fillsGap) {
        this(today, fillsGap, List.of(), null);
    }
}
