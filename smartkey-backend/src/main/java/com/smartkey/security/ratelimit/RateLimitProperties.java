package com.smartkey.security.ratelimit;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "smartkey.rate-limit")
public record RateLimitProperties(
        @DefaultValue("1m") Duration window,
        @DefaultValue("30") int loginPerIp,
        @DefaultValue("10") int loginPerAccount,
        @DefaultValue("5") int registerPerIp,
        @DefaultValue("5") int accountActionPerIp,
        @DefaultValue("20") int refreshPerIp,
        @DefaultValue("10") int refreshPerToken,
        @DefaultValue("10") int bookingPerIp,
        @DefaultValue("5") int bookingPerCabin,
        @DefaultValue("60") int guestLinkGetPerIp,
        @DefaultValue("10") int guestLinkCancelPerIp,
        @DefaultValue("10") int guestLinkStayRequestPerIp,
        @DefaultValue("60") int accessPerDevice,
        @DefaultValue("30") int accessPerIp,
        @DefaultValue("10") int accessPerCabin,
        @DefaultValue("") String trustedProxies) {
}
