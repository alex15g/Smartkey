package com.smartkey.device.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.DeviceTopic;
import com.smartkey.device.protocol.Topics;

//durable record of an inbound message that is acknowledged without being processed
//the payload is rebuilt from the fields the handler reads, the code of a scan is never kept
@Component
public class DeadLetterStore {

    public enum Reason { INVALID_PAYLOAD, PROCESSING_FAILED }

    private static final int MAX_TEXT = 100;
    private static final List<String> ACK_FIELDS = List.of("messageId", "commandId", "status", "at");
    private static final List<String> EVENT_FIELDS = List.of("messageId", "type", "slot", "occurredAt",
            "codeRef", "outcome", "syncVersion", "late", "previousMode");
    private static final List<String> STATUS_FIELDS = List.of("online", "firmware", "mode", "at");

    private static final Duration ALERT_INTERVAL = Duration.ofHours(1);

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final KeyBoxRepository boxes;
    private final DeviceEventRecorder recorder;

    public DeadLetterStore(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock, KeyBoxRepository boxes,
                           DeviceEventRecorder recorder) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
        this.boxes = boxes;
        this.recorder = recorder;
    }

    //own transaction, the handler transaction is already rolled back and must not take this row with it
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void save(String topic, String payload, Reason reason, String errorType) {
        Optional<DeviceTopic> target = Topics.parse(topic);
        Channel channel = target.map(DeviceTopic::channel).orElse(null);
        JsonNode json = readObject(payload);
        UUID messageId = json == null ? null : messageId(json);
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.update("""
                insert into device_dead_letters (dedup_key, message_id, topic, device_id, channel, payload,
                    reason, error_type, first_failed_at, last_failed_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (dedup_key) do update
                    set attempts = device_dead_letters.attempts + 1,
                        last_failed_at = excluded.last_failed_at,
                        reason = excluded.reason,
                        error_type = excluded.error_type
                """,
                dedupKey(topic, payload, channel, messageId), messageId, truncate(topic, 255),
                target.map(found -> truncate(found.deviceId(), 64)).orElse(null),
                channel == null ? null : channel.name(), sanitize(channel, json, messageId),
                reason.name(), errorType == null ? null : truncate(errorType, 300), now, now);
    }

    //one batch per transaction so a large backlog does not hold a long lock
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int purgeBatch(Instant before, int batchSize) {
        return jdbc.update("delete from device_dead_letters where id in (select id from device_dead_letters "
                + "where last_failed_at < ? order by last_failed_at limit ?)", Timestamp.from(before), batchSize);
    }

    //one owner alert per box and hour, a box that keeps sending bad messages does not flood the owner
    //called after the dead letter is committed, a failure here never blocks the acknowledgement
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alertOwner(String topic) {
        Optional<DeviceTopic> target = Topics.parse(topic);
        if (target.isEmpty()) {
            return;
        }
        boxes.findByDeviceId(target.get().deviceId()).ifPresent(box -> {
            Instant now = clock.instant();
            Boolean recent = jdbc.queryForObject("select exists (select 1 from device_events where key_box_id = ? "
                            + "and type = ? and received_at > ?)", Boolean.class, box.getId(),
                    EventType.DEVICE_MESSAGE_REJECTED.name(), Timestamp.from(now.minus(ALERT_INTERVAL)));
            if (!Boolean.TRUE.equals(recent)) {
                recorder.record(box, null, EventType.DEVICE_MESSAGE_REJECTED, now, null);
            }
        });
    }

    //the box id is unique, without it a hash of a non scan message stands in, a scan is never hashed
    private String dedupKey(String topic, String payload, Channel channel, UUID messageId) {
        if (messageId != null) {
            return messageId.toString();
        }
        if (channel == Channel.SCAN) {
            return null;
        }
        return "sha256:" + sha256(topic + "\n" + payload);
    }

    private String sanitize(Channel channel, JsonNode json, UUID messageId) {
        if (json == null || channel == null) {
            return null;
        }
        ObjectNode safe = switch (channel) {
            case SCAN -> copyScan(json, messageId);
            case ACKS -> copy(json, ACK_FIELDS);
            case EVENTS -> copyEvent(json);
            case STATUS -> copyStatus(json);
            case COMMANDS -> null;
        };
        return safe == null ? null : safe.toString();
    }

    //a scan keeps only typed identifiers, no free text that could carry the code
    private ObjectNode copyScan(JsonNode json, UUID messageId) {
        ObjectNode safe = mapper.createObjectNode();
        if (messageId != null) {
            safe.put("messageId", messageId.toString());
        }
        JsonNode slot = json.get("slot");
        if (slot != null && slot.isIntegralNumber() && slot.canConvertToInt()) {
            safe.put("slot", slot.intValue());
        }
        return safe;
    }

    //same rule as the event history: detail only for a known mode change
    private ObjectNode copyEvent(JsonNode json) {
        ObjectNode safe = copy(json, EVENT_FIELDS);
        String type = json.path("type").asText(null);
        String detail = json.path("detail").asText(null);
        if (EventType.MODE_CHANGED.name().equals(type) && ("ONLINE".equals(detail) || "DEGRADED".equals(detail))) {
            safe.put("detail", detail);
        }
        return safe;
    }

    //the sensor snapshot keeps only an integer slot and boolean sensors per entry
    private ObjectNode copyStatus(JsonNode json) {
        ObjectNode safe = copy(json, STATUS_FIELDS);
        JsonNode slots = json.get("slots");
        if (slots == null || !slots.isArray()) {
            return safe;
        }
        ArrayNode copied = safe.putArray("slots");
        int count = 0;
        for (JsonNode entry : slots) {
            if (count++ >= SlotSnapshotReconciler.MAX_SLOTS) {
                break;
            }
            ObjectNode item = mapper.createObjectNode();
            JsonNode slot = entry.get("slot");
            if (slot != null && slot.isIntegralNumber() && slot.canConvertToInt()) {
                item.put("slot", slot.intValue());
            }
            for (String sensor : List.of("doorOpen", "keyPresent")) {
                JsonNode value = entry.get(sensor);
                if (value != null && value.isBoolean()) {
                    item.put(sensor, value.booleanValue());
                }
            }
            copied.add(item);
        }
        return safe;
    }

    //only scalar values are copied, a nested object could hide anything
    private ObjectNode copy(JsonNode json, List<String> fields) {
        ObjectNode safe = mapper.createObjectNode();
        for (String field : fields) {
            JsonNode value = json.get(field);
            if (value == null || !value.isValueNode()) {
                continue;
            }
            if (value.isTextual()) {
                safe.put(field, truncate(value.asText(), MAX_TEXT));
            } else {
                safe.set(field, value);
            }
        }
        return safe;
    }

    private JsonNode readObject(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            JsonNode json = mapper.readTree(payload);
            return json != null && json.isObject() ? json : null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private UUID messageId(JsonNode json) {
        JsonNode value = json.get("messageId");
        if (value == null || !value.isTextual()) {
            return null;
        }
        try {
            return UUID.fromString(value.asText());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("sha-256 is not available", ex);
        }
    }
}
