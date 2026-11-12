package com.smartkey.access.service;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

//six digits, uniform, leading zeros kept
@Component
public class SecureRandomCodeGenerator implements CodeGenerator {

    private static final int BOUND = 1_000_000;

    private final SecureRandom random = new SecureRandom();

    @Override
    public String next() {
        return String.format("%06d", random.nextInt(BOUND));
    }
}
