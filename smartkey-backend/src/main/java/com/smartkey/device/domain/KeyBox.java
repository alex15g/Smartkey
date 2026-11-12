package com.smartkey.device.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "key_boxes")
public class KeyBox {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(name = "device_id", nullable = false, updatable = false, length = 64)
    private String deviceId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false)
    private boolean online;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private KeyBoxMode mode;

    @Column(name = "firmware_version", length = 40)
    private String firmwareVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected KeyBox() {
        //for jpa
    }

    public KeyBox(UUID ownerId, String deviceId, String name, Instant now) {
        this.ownerId = ownerId;
        this.deviceId = deviceId;
        this.name = name;
        this.online = false;
        this.mode = KeyBoxMode.ONLINE;
        this.createdAt = now;
    }

    //any message from the box proves it is alive
    public void touch(Instant now) {
        this.lastSeenAt = now;
    }

    //returns true when the box was offline before
    public boolean heartbeat(Instant now, String firmware, KeyBoxMode reportedMode) {
        boolean wasOffline = !online;
        this.online = true;
        this.lastSeenAt = now;
        if (firmware != null) {
            this.firmwareVersion = firmware;
        }
        if (reportedMode != null) {
            this.mode = reportedMode;
        }
        return wasOffline;
    }

    //returns true when the box was online before
    public boolean markOffline() {
        boolean wasOnline = online;
        this.online = false;
        return wasOnline;
    }

    public void changeMode(KeyBoxMode newMode) {
        this.mode = newMode;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getName() {
        return name;
    }

    public boolean isOnline() {
        return online;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    public KeyBoxMode getMode() {
        return mode;
    }

    public String getFirmwareVersion() {
        return firmwareVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
