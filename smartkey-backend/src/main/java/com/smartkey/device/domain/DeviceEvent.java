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
    //detail of an unauthorized opening that happened while the box was offline
    public static final String OFFLINE_DETAIL = "OFFLINE";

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

    //the box sent it after a reconnect, not when it happened
    @Column(nullable = false, updatable = false)
    private boolean late;

    @Column(name = "previous_mode", updatable = false, length = 20)
    private String previousMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "offline_check", length = 10)
    private OfflineCheck offlineCheck;

    //the offline code report that justifies this door opening
    @Column(name = "matched_event_id")
    private UUID matchedEventId;

    protected DeviceEvent() {
        //for jpa
    }

    public DeviceEvent(UUID keyBoxId, Integer slotNumber, EventType type, Instant occurredAt,
                       Instant receivedAt, String detail) {
        this(keyBoxId, slotNumber, type, occurredAt, receivedAt, detail, false, null);
    }

    public DeviceEvent(UUID keyBoxId, Integer slotNumber, EventType type, Instant occurredAt,
                       Instant receivedAt, String detail, boolean late, String previousMode) {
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
        this.late = late;
        this.previousMode = type == EventType.MODE_CHANGED && isMode(previousMode) ? previousMode : null;
    }

    //only fixed words are kept, free text from the box never reaches the database
    private static String acceptedDetail(EventType type, String detail) {
        if (type == EventType.MODE_CHANGED && isMode(detail)) {
            return detail;
        }
        if (type == EventType.UNAUTHORIZED_DOOR_OPEN && OFFLINE_DETAIL.equals(detail)) {
            return detail;
        }
        return null;
    }

    private static boolean isMode(String value) {
        return "ONLINE".equals(value) || "DEGRADED".equals(value);
    }

    public void markOfflinePending() {
        this.offlineCheck = OfflineCheck.PENDING;
    }

    public void matchOfflineCode(UUID codeEventId) {
        this.offlineCheck = OfflineCheck.MATCHED;
        this.matchedEventId = codeEventId;
    }

    public void markOfflineAlerted() {
        this.offlineCheck = OfflineCheck.ALERTED;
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

    public boolean isLate() {
        return late;
    }

    public String getPreviousMode() {
        return previousMode;
    }

    public OfflineCheck getOfflineCheck() {
        return offlineCheck;
    }

    public UUID getMatchedEventId() {
        return matchedEventId;
    }
}
