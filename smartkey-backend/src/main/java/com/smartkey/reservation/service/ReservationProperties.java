package com.smartkey.reservation.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//departure grace: how long after check-out the key can stay out, it is the end of the departure pin window
//and the moment a checked-in stay becomes overdue, so the two always agree
//stay time max shift: how far an early check-in or late check-out request can move the standard time
@ConfigurationProperties(prefix = "smartkey.reservation")
public record ReservationProperties(@DefaultValue("2h") Duration departureGrace,
                                  @DefaultValue("6h") Duration stayTimeMaxShift) {
}
