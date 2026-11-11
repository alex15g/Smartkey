package com.smartkey.shared.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    // one clock bean so time can be faked in tests
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
