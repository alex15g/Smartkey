package com.smartkey.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.smartkey.access.service.SecureRandomCodeGenerator;

class SecureRandomCodeGeneratorTest {

    private final SecureRandomCodeGenerator generator = new SecureRandomCodeGenerator();

    @Test
    void codesHaveExactlySixDigits() {
        for (int i = 0; i < 2000; i++) {
            assertThat(generator.next()).matches("\\d{6}");
        }
    }

    @Test
    void codesAreNotConstant() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            seen.add(generator.next());
        }
        assertThat(seen.size()).isGreaterThan(150);
    }
}
