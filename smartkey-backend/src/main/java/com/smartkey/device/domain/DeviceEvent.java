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
@Table(name = "device_events")
public class DeviceEvent {

    public static final int MAX_DETAIL_LENGTH = 256;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "key_box_id", nullable = false, updatable = false)
    private UUID keyBoxId;

    @Column(name = "slot_number", updatable = false)
    private Integer slotNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 40)
    private EventType type;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(updatable = false, columnDefinition = "text")
    private String detail;

    protected DeviceEvent() {
        //for jpa
    }

    public DeviceEvent(UUID keyBoxId, Integer slotNumber, EventType type, Instant occurredAt,
                       Instant receivedAt, String detail) {
        String acceptedDetail = acceptedDetail(type, detail);
        if (acceptedDetail != null && acceptedDetail.codePointCount(0, acceptedDetail.length()) > MAX_DETAIL_LENGTH) {
            throw new IllegalArgumentException("event detail is too long");
        }
        this.keyBoxId = keyBoxId;
        this.slotNumber = slotNumber;
        this.type = type;
        this.occurredAt = occurredAt;
        this.receivedAt = receivedAt;
        this.detail = acceptedDetail;
    }

    private static String acceptedDetail(EventType type, String detail) {
        if (type == EventType.MODE_CHANGED && ("ONLINE".equals(detail) || "DEGRADED".equals(detail))) {
            return detail;
        }
        return null;
    }

    public UUID getId() {
        return id;
    }

    public UUID getKeyBoxId() {
        return keyBoxId;
    }

    public Integer getSlotNumber() {
        return slotNumber;
    }

    public EventType getType() {
        return type;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public String getDetail() {
        return detail;
    }
}
