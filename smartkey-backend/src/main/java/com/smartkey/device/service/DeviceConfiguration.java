package com.smartkey.device.service;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.smartkey.device.mqtt.MqttProperties;

@Configuration
@EnableConfigurationProperties({DeviceProperties.class, MqttProperties.class})
public class DeviceConfiguration {
}
