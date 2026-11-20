package com.smartkey.device.domain;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.access.domain.AccessPhase;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

//a row of the transactional outbox, it is saved in the same transaction as the business change
//the id is the command id that the box sees, so a repeated delivery is easy to spot
@Entity
@Table(name = "device_commands")
public class DeviceCommand {

    @Id
    private UUID id;

    @Column(name = "key_box_id", nullable = false, updatable = false)
    private UUID keyBoxId;

    @Column(name = "device_id", nullable = false, updatable = false, length = 64)
    private String deviceId;

    @Column(name = "slot_number", updatable = false)
    private Integer slotNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private CommandType type;

    //the exact json that goes on the wire, a retry sends the same bytes
    //a code sync payload is rewritten without its verification data once the command is over
    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "sync_version", updatable = false)
    private Long syncVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CommandStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "last_publish_attempt_at")
    private Instant lastPublishAttemptAt;

    @Column(name = "last_publish_error", length = 80)
    private String lastPublishError;

    @Column(name = "acked_at")
    private Instant ackedAt;

    @Column(name = "access_code_id", updatable = false)
    private UUID accessCodeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "access_phase", updatable = false, length = 20)
    private AccessPhase accessPhase;

    protected DeviceCommand() {
        //for jpa
    }

    public DeviceCommand(UUID id, KeyBox box, Integer slotNumber, CommandType type, String payload,
                         Instant createdAt, Instant expiresAt) {
        this.id = id;
        this.keyBoxId = box.getId();
        this.deviceId = box.getDeviceId();
        this.slotNumber = slotNumber;
        this.type = type;
        this.payload = payload;
        this.status = CommandStatus.PENDING;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    //the code phase this unlock consumed, needed to give it back after a definitive failure
    public void linkAccessCode(UUID codeId, AccessPhase phase) {
        this.accessCodeId = codeId;
        this.accessPhase = phase;
    }

    //the code set version this sync carries
    public void linkSyncVersion(long version) {
        this.syncVersion = version;
    }

    //verification data must not stay in the outbox after the command ended
    private void redactSensitivePayload() {
        if (type == CommandType.SYNC_CODES) {
            this.payload = "{\"commandId\":\"" + id + "\",\"type\":\"SYNC_CODES\",\"redacted\":true}";
        }
    }

    public boolean isExpiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public void markPublishAttempt(Instant now) {
        this.status = CommandStatus.SENT;
        this.attempts++;
        this.lastPublishAttemptAt = now;
    }

    public void markPublished(Instant now) {
        this.sentAt = now;
        this.lastPublishError = null;
    }

    public void markPublishFailure(String reason) {
        this.lastPublishError = reason;
    }

    //no ack in time, try again or give up
    public void requeue(int maxAttempts) {
        this.status = attempts >= maxAttempts ? CommandStatus.FAILED : CommandStatus.PENDING;
        if (isTerminal()) {
            redactSensitivePayload();
        }
    }

    public void fail() {
        this.status = CommandStatus.FAILED;
        redactSensitivePayload();
    }

    public void acknowledge(Instant now) {
        this.status = CommandStatus.ACKED;
        this.ackedAt = now;
        redactSensitivePayload();
    }

    public void reject(Instant now) {
        this.status = CommandStatus.REJECTED;
        this.ackedAt = now;
        redactSensitivePayload();
    }

    public void expire() {
        this.status = CommandStatus.EXPIRED;
        redactSensitivePayload();
    }

    public boolean isTerminal() {
        return CommandStatus.terminal().contains(status);
    }

    public UUID getId() {
        return id;
    }

    public UUID getKeyBoxId() {
        return keyBoxId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public Integer getSlotNumber() {
        return slotNumber;
    }

    public CommandType getType() {
        return type;
    }

    public String getPayload() {
        return payload;
    }

    public Long getSyncVersion() {
        return syncVersion;
    }

    public CommandStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getLastPublishAttemptAt() {
        return lastPublishAttemptAt;
    }

    public String getLastPublishError() {
        return lastPublishError;
    }

    public UUID getAccessCodeId() {
        return accessCodeId;
    }

    public AccessPhase getAccessPhase() {
        return accessPhase;
    }

    public Instant getAckedAt() {
        return ackedAt;
    }
}
