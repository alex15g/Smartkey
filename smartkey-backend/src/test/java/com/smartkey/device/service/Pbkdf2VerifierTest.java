package com.smartkey.device.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

class Pbkdf2VerifierTest {

    private static final String DEVICE = "box-test";

    @Test
    void derivationMatchesKnownPbkdf2Sha256Vectors() {
        byte[] salt = "salt".getBytes(StandardCharsets.UTF_8);

        assertThat(hex(Pbkdf2Verifier.derive("password", salt, 1)))
                .isEqualTo("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b");
        assertThat(hex(Pbkdf2Verifier.derive("password", salt, 2)))
                .isEqualTo("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43");
        assertThat(hex(Pbkdf2Verifier.derive("password", salt, 4096)))
                .isEqualTo("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a");
    }

    @Test
    void correctPinMatches() {
        Pbkdf2Verifier.Verifier verifier = Pbkdf2Verifier.create(DEVICE, 1, "12345678", 1000);

        assertThat(Pbkdf2Verifier.matches(DEVICE, 1, "12345678", verifier)).isTrue();
        assertThat(verifier.iterations()).isEqualTo(1000);
    }

    @Test
    void wrongPinWrongSlotAndWrongDeviceDoNotMatch() {
        Pbkdf2Verifier.Verifier verifier = Pbkdf2Verifier.create(DEVICE, 1, "12345678", 1000);

        assertThat(Pbkdf2Verifier.matches(DEVICE, 1, "12345679", verifier)).isFalse();
        assertThat(Pbkdf2Verifier.matches(DEVICE, 2, "12345678", verifier)).isFalse();
        assertThat(Pbkdf2Verifier.matches("other-box", 1, "12345678", verifier)).isFalse();
    }

    @Test
    void everyVerifierHasItsOwnSaltAndNeverContainsThePin() {
        Pbkdf2Verifier.Verifier first = Pbkdf2Verifier.create(DEVICE, 1, "12345678", 1000);
        Pbkdf2Verifier.Verifier second = Pbkdf2Verifier.create(DEVICE, 1, "12345678", 1000);

        assertThat(first.salt()).isNotEqualTo(second.salt());
        assertThat(first.hash()).isNotEqualTo(second.hash());
        assertThat(Base64.getDecoder().decode(first.salt())).hasSize(16);
        assertThat(Base64.getDecoder().decode(first.hash())).hasSize(32);
        assertThat(first.salt() + first.hash()).doesNotContain("12345678");
    }

    private String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
