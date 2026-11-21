package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.access.service.CardUidHasher;
import com.smartkey.access.service.CodeHasher;

class CardUidHasherTest {

    private static final String PEPPER = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String OTHER_PEPPER = Base64.getEncoder().encodeToString("x".repeat(32).getBytes());

    private final CardUidHasher hasher = hasherWith(PEPPER);

    @Test
    void sameUidGivesTheSameHashWhateverTheWayItIsWritten() {
        String plain = hasher.hash("04A1B2C3");

        assertThat(plain).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(hasher.hash("04a1b2c3")).isEqualTo(plain);
        assertThat(hasher.hash("04:A1:B2:C3")).isEqualTo(plain);
        assertThat(hasher.hash(" 04-a1-b2-c3 ")).isEqualTo(plain);
    }

    @Test
    void differentUidOrPepperGivesADifferentHash() {
        assertThat(hasher.hash("04A1B2C3")).isNotEqualTo(hasher.hash("04A1B2C4"));
        assertThat(hasher.hash("04A1B2C3")).isNotEqualTo(hasherWith(OTHER_PEPPER).hash("04A1B2C3"));
    }

    @Test
    void theHashOfAUidIsNotTheHashOfTheSameTextAsAnAccessCode() {
        CodeHasher codes = new CodeHasher(properties(PEPPER));

        assertThat(hasher.hash("04A1B2C3")).isNotEqualTo(codes.hash(UUID.randomUUID(), "box-a", "04A1B2C3"));
        assertThat(hasher.hash("04A1B2C3")).isNotEqualTo(codes.hashPrivateIdentifier("other-purpose", "04A1B2C3"));
    }

    @Test
    void acceptsFourSevenAndTenByteUids() {
        assertThat(hasher.normalize("04A1B2C3")).isEqualTo("04A1B2C3");
        assertThat(hasher.normalize("04a1b2c3d4e5f6")).isEqualTo("04A1B2C3D4E5F6");
        assertThat(hasher.normalize("04A1B2C3D4E5F60718AA")).hasSize(20);
    }

    @Test
    void refusesAMalformedUidWithoutRepeatingIt() {
        for (String bad : new String[] {null, "", "  ", "04A1B2", "04A1B2C", "04A1B2C3D", "ZZZZZZZZ", "04A1B2C3D4E5F60718AABB",
                "04A1 B2C3 ??"}) {
            assertThatThrownBy(() -> hasher.hash(bad)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("8 to 20 hexadecimal");
        }
        assertThatThrownBy(() -> hasher.hash("ZZ-SECRET-UID")).hasMessageNotContaining("SECRET");
    }

    private CardUidHasher hasherWith(String pepper) {
        return new CardUidHasher(new CodeHasher(properties(pepper)));
    }

    private AccessProperties properties(String pepper) {
        return new AccessProperties(pepper, "key", 5, Duration.ofMinutes(10), Duration.ofHours(2), Duration.ofHours(2));
    }
}
