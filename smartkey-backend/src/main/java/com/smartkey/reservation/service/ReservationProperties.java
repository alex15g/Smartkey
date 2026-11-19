package com.smartkey.reservation.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//overdue tolerance: how long after check-out the key can stay out before the stay is overdue
//stay time max shift: how far an early check-in or late check-out request can move the standard time
@ConfigurationProperties(prefix = "smartkey.reservation")
public record ReservationProperties(@DefaultValue("1h") Duration overdueTolerance,
                                  @DefaultValue("6h") Duration stayTimeMaxShift) {
}
