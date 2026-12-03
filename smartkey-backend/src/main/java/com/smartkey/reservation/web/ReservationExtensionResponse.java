package com.smartkey.reservation.web;

//priceRecalculated is false when the price was set by hand or has extras or a coupon, the owner then adjusts it
public record ReservationExtensionResponse(ReservationResponse reservation, boolean priceRecalculated) {
}
