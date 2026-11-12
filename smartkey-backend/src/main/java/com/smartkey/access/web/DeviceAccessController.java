package com.smartkey.access.web;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.context.annotation.Profile;

import com.smartkey.access.service.AccessVerificationService;
import com.smartkey.access.service.DeviceKeyGuard;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import com.smartkey.security.ratelimit.ClientAddressResolver;
import com.smartkey.security.ratelimit.RateLimitProperties;
import com.smartkey.security.ratelimit.RateLimitService;

//called by the key box or by the simulator, every outcome is a normal 200 answer
@RestController
@Profile("development")
@RequestMapping("/api/device/access")
public class DeviceAccessController {

    private static final String DEVICE_KEY_HEADER = "X-Device-Key";

    private final AccessVerificationService verification;
    private final DeviceKeyGuard deviceKeyGuard;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final ClientAddressResolver clientAddresses;

    public DeviceAccessController(AccessVerificationService verification, DeviceKeyGuard deviceKeyGuard,
                                  RateLimitService rateLimits, RateLimitProperties rateLimitProperties,
                                  ClientAddressResolver clientAddresses) {
        this.verification = verification;
        this.deviceKeyGuard = deviceKeyGuard;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
    }

    @PostMapping("/verify")
    public VerifyResponse verify(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String deviceKey,
                                 @Valid @RequestBody VerifyRequest request, HttpServletRequest servletRequest) {
        deviceKeyGuard.require(deviceKey);
        rateLimits.check("access-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.accessPerIp(), rateLimitProperties.window());
        rateLimits.check("access-cabin", request.cabinId().toString(),
                rateLimitProperties.accessPerCabin(), rateLimitProperties.window());
        return VerifyResponse.from(verification.verify(request.cabinId(), request.code()));
    }
}
