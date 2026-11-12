package com.smartkey.access.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.smartkey.access.config.AccessProperties;

//hmac with a secret pepper, a stolen database does not reveal the codes
//cabin and device identity bind the code to its assigned lock
@Component
public class CodeHasher {

    private static final String ALGORITHM = "HmacSHA256";
    private static final int MIN_PEPPER_BYTES = 32;

    private final SecretKeySpec key;

    public CodeHasher(AccessProperties properties) {
        this.key = new SecretKeySpec(decodePepper(properties.pepper()), ALGORITHM);
    }

    public String hash(UUID cabinId, String deviceId, String code) {
        return hashValue(cabinId + ":" + deviceId + ":" + code);
    }

    //purpose keeps private identifiers separate from access-code hashes
    public String hashPrivateIdentifier(String purpose, String value) {
        return hashValue("smartkey:" + purpose + ":" + value);
    }

    private String hashValue(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("hmac is not available", ex);
        }
    }

    private byte[] decodePepper(String base64) {
        if (base64 == null || base64.isBlank()) {
            throw new IllegalStateException("SMARTKEY_ACCESS_PEPPER is not set");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("SMARTKEY_ACCESS_PEPPER must be valid base64", ex);
        }
        if (bytes.length < MIN_PEPPER_BYTES) {
            throw new IllegalStateException("SMARTKEY_ACCESS_PEPPER must decode to at least 32 bytes");
        }
        return bytes;
    }
}
