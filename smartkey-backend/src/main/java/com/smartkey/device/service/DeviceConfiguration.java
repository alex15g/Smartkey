package com.smartkey.device.service;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.smartkey.device.mqtt.MqttProperties;
import com.smartkey.device.mqtt.MqttProvisioningProperties;

@Configuration
@EnableConfigurationProperties({DeviceProperties.class, OfflineCodeProperties.class, MqttProperties.class,
        MqttProvisioningProperties.class, DoorAlertProperties.class})
public class DeviceConfiguration {
}
