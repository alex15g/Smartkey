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

//called by the key box or by the simulator, every outcome is a normal 200 answer
@RestController
@Profile("development")
@RequestMapping("/api/device/access")
public class DeviceAccessController {

    private static final String DEVICE_KEY_HEADER = "X-Device-Key";

    private final AccessVerificationService verification;
    private final DeviceKeyGuard deviceKeyGuard;

    public DeviceAccessController(AccessVerificationService verification, DeviceKeyGuard deviceKeyGuard) {
        this.verification = verification;
        this.deviceKeyGuard = deviceKeyGuard;
    }

    @PostMapping("/verify")
    public VerifyResponse verify(@RequestHeader(value = DEVICE_KEY_HEADER, required = false) String deviceKey,
                                 @Valid @RequestBody VerifyRequest request) {
        deviceKeyGuard.require(deviceKey);
        return VerifyResponse.from(verification.verify(request.cabinId(), request.code()));
    }
}
