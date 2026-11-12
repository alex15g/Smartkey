package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.smartkey.access.config.AccessProperties;
import com.smartkey.access.service.CodeHasher;

class CodeHasherTest {

    private static final String PEPPER = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String OTHER_PEPPER = Base64.getEncoder().encodeToString("x".repeat(32).getBytes());

    private final UUID cabin = UUID.randomUUID();

    @Test
    void sameInputGivesTheSameHash() {
        CodeHasher hasher = hasher(PEPPER);

        assertThat(hasher.hash(cabin, "box-a", "123456"))
                .isEqualTo(hasher.hash(cabin, "box-a", "123456")).hasSize(64);
    }

    @Test
    void differentCodeOrCabinGivesDifferentHash() {
        CodeHasher hasher = hasher(PEPPER);

        assertThat(hasher.hash(cabin, "box-a", "123456"))
                .isNotEqualTo(hasher.hash(cabin, "box-a", "123457"));
        assertThat(hasher.hash(cabin, "box-a", "123456"))
                .isNotEqualTo(hasher.hash(UUID.randomUUID(), "box-a", "123456"));
        assertThat(hasher.hash(cabin, "box-a", "123456"))
                .isNotEqualTo(hasher.hash(cabin, "box-b", "123456"));
    }

    @Test
    void differentPepperGivesDifferentHash() {
        assertThat(hasher(PEPPER).hash(cabin, "box-a", "123456"))
                .isNotEqualTo(hasher(OTHER_PEPPER).hash(cabin, "box-a", "123456"));
    }

    @Test
    void missingOrShortPepperIsRejected() {
        assertThatThrownBy(() -> hasher("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> hasher(Base64.getEncoder().encodeToString(new byte[8])))
                .isInstanceOf(IllegalStateException.class);
    }

    private CodeHasher hasher(String pepper) {
        return new CodeHasher(new AccessProperties(pepper, "key", 5, Duration.ofMinutes(10), Duration.ofHours(2), Duration.ofHours(2)));
    }
}
