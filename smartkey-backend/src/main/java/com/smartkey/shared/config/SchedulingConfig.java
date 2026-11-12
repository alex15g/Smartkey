package com.smartkey.shared.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

//tests turn it off with smartkey.scheduling.enabled=false and call the jobs by hand
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "smartkey.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
