package com.smartkey.device.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//pbkdf2 iterations: cost of one check on the box, carried in every entry so it can change without a protocol change
//max backup codes: live backup codes of one slot
//backup validity: default life of a new backup code
//clock tolerance: how far a box timestamp may fall outside the validity window and still count as in time
@ConfigurationProperties(prefix = "smartkey.offline")
public record OfflineCodeProperties(
        @DefaultValue("120000") int pbkdf2Iterations,
        @DefaultValue("3") int maxBackupCodesPerSlot,
        @DefaultValue("90d") Duration backupValidity,
        @DefaultValue("5m") Duration clockTolerance) {

    public OfflineCodeProperties {
        if (pbkdf2Iterations < 1) {
            throw new IllegalArgumentException("smartkey.offline.pbkdf2-iterations must be at least 1");
        }
        if (maxBackupCodesPerSlot < 1) {
            throw new IllegalArgumentException("smartkey.offline.max-backup-codes-per-slot must be at least 1");
        }
        if (backupValidity == null || backupValidity.isZero() || backupValidity.isNegative()) {
            throw new IllegalArgumentException("smartkey.offline.backup-validity must be a positive duration");
        }
        if (clockTolerance == null || clockTolerance.isNegative()) {
            throw new IllegalArgumentException("smartkey.offline.clock-tolerance must not be negative");
        }
    }
}
