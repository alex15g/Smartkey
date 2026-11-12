package com.smartkey.access.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.stereotype.Component;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.shared.error.UnauthorizedException;

//temporary protection of the scan endpoint until every box has its own identity
//without a configured key the endpoint refuses everything
@Component
public class DeviceKeyGuard {

    private final byte[] expected;

    public DeviceKeyGuard(AccessProperties properties) {
        String key = properties.deviceKey();
        this.expected = key == null ? new byte[0] : key.getBytes(StandardCharsets.UTF_8);
    }

    public void require(String presented) {
        boolean valid = expected.length > 0 && presented != null
                && MessageDigest.isEqual(expected, presented.getBytes(StandardCharsets.UTF_8));
        if (!valid) {
            throw new UnauthorizedException("invalid device key");
        }
    }
}
