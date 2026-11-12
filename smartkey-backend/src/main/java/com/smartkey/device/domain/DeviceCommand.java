package com.smartkey.device.domain;

import java.time.Instant;
import java.util.UUID;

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
    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String payload;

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

    @Column(name = "acked_at")
    private Instant ackedAt;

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

    public boolean isExpiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public void markSent(Instant now) {
        this.status = CommandStatus.SENT;
        this.attempts++;
        this.sentAt = now;
    }

    //the broker did not take the message, it stays pending until the attempts are used
    public void publishFailed(int maxAttempts) {
        this.attempts++;
        if (attempts >= maxAttempts) {
            this.status = CommandStatus.FAILED;
        }
    }

    //no ack in time, try again or give up
    public void requeue(int maxAttempts) {
        this.status = attempts >= maxAttempts ? CommandStatus.FAILED : CommandStatus.PENDING;
    }

    public void acknowledge(Instant now) {
        this.status = CommandStatus.ACKED;
        this.ackedAt = now;
    }

    public void reject(Instant now) {
        this.status = CommandStatus.REJECTED;
        this.ackedAt = now;
    }

    public void expire() {
        this.status = CommandStatus.EXPIRED;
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

    public Instant getAckedAt() {
        return ackedAt;
    }
}
