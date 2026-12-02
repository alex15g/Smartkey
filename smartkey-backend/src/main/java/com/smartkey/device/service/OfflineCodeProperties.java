package com.smartkey.device.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

//pbkdf2 iterations: cost of one check on the box, carried in every entry so it can change without a protocol change
//max backup codes: live backup codes of one slot
//backup validity: default life of a new backup code, 30 days because the list is never renewed on its own
//(the pin is shown once and not stored, so the owner has to create a new code before the old one expires)
//clock tolerance: how far a box timestamp may fall outside the validity window and still count as in time
//door match window: a door opened in degraded mode is justified by a code report of the same slot this long before it
//door match wait: the longest wait for that report when the box never says it is back online
@ConfigurationProperties(prefix = "smartkey.offline")
public record OfflineCodeProperties(
        @DefaultValue("120000") int pbkdf2Iterations,
        @DefaultValue("3") int maxBackupCodesPerSlot,
        @DefaultValue("30d") Duration backupValidity,
        @DefaultValue("5m") Duration clockTolerance,
        @DefaultValue("2m") Duration doorMatchWindow,
        @DefaultValue("5m") Duration doorMatchWait) {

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
        if (doorMatchWindow == null || doorMatchWindow.isZero() || doorMatchWindow.isNegative()) {
            throw new IllegalArgumentException("smartkey.offline.door-match-window must be a positive duration");
        }
        if (doorMatchWait == null || doorMatchWait.isZero() || doorMatchWait.isNegative()) {
            throw new IllegalArgumentException("smartkey.offline.door-match-wait must be a positive duration");
        }
    }
}
