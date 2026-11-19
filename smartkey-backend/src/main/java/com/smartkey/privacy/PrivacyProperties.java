package com.smartkey.privacy;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

//guest retention days: how long after check-out a finished reservation keeps its guest data
//the default is a placeholder until the legal review (DEC-11)
//notice version: stored with the guest consent, change it when the privacy notice changes
@Validated
@ConfigurationProperties(prefix = "smartkey.privacy")
public record PrivacyProperties(@DefaultValue("365") @Min(1) int guestRetentionDays,
                                @DefaultValue("placeholder-1") @NotBlank @Size(max = 80) String noticeVersion) {
}
