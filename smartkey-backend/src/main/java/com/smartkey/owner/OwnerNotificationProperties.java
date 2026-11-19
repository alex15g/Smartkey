package com.smartkey.owner;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//missing codes lead: how long before check-in a confirmed stay without delivered codes alerts the owner
//missing codes grace: how long after the code message was due the owner is still not alerted
@ConfigurationProperties(prefix = "smartkey.owner-notifications")
public record OwnerNotificationProperties(@DefaultValue("6h") Duration missingCodesLead,
                                          @DefaultValue("30m") Duration missingCodesGrace) {
}
