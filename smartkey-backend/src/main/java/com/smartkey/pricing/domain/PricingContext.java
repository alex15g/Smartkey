package com.smartkey.pricing.domain;

import java.time.LocalDate;

//facts about the request that are not part of the cabin rules
//today is the current date in the property timezone, null switches the last-minute rule off
//fillsGap is true when other stays or blocks touch both ends of the requested period
public record PricingContext(LocalDate today, boolean fillsGap) {

    public static final PricingContext NONE = new PricingContext(null, false);
}
