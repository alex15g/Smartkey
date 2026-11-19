package com.smartkey.owner;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(OwnerNotificationProperties.class)
public class OwnerConfiguration {
}
