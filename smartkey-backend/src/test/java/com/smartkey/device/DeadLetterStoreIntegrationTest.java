package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.device.domain.EventType;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.DeadLetterStore;
import com.smartkey.device.service.DeviceEventRecorder;

class DeadLetterStoreIntegrationTest extends DeviceTestSupport {

    private static final String CODE = "918273";

    @Autowired
    private DeadLetterStore deadLetters;

    @Autowired
    private TransactionTemplate transactions;

    @MockitoSpyBean
    private DeviceEventRecorder recorder;

    @Test
    void scanIsStoredWithoutTheCode() {
        UUID messageId = UUID.randomUUID();
        String topic = Topics.of(newDeviceId(), Channel.SCAN);

        deadLetters.save(topic, "{\"messageId\":\"" + messageId + "\",\"slot\":1,\"code\":\"" + CODE
                + "\",\"scannedAt\":\"" + CODE + "\",\"extra\":{\"code\":\"" + CODE + "\"}}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");

        Map<String, Object> row = rowFor(messageId);
        assertThat(row.get("channel")).isEqualTo("SCAN");
        assertThat(row.get("payload")).isEqualTo("{\"messageId\":\"" + messageId + "\",\"slot\":1}");
        assertThat(codeOccurrences()).isZero();
    }

    @Test
    void cardScanIsStoredWithoutTheUidAndTheType() {
        UUID messageId = UUID.randomUUID();
        String uid = "04A1B2C3D4";
        String topic = Topics.of(newDeviceId(), Channel.SCAN);

        deadLetters.save(topic, "{\"messageId\":\"" + messageId + "\",\"type\":\"RFID\",\"slot\":1,\"uid\":\"" + uid
                + "\",\"scannedAt\":\"" + uid + "\",\"extra\":{\"uid\":\"" + uid + "\"}}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");

        assertThat(rowFor(messageId).get("payload")).isEqualTo("{\"messageId\":\"" + messageId + "\",\"slot\":1}");
        assertThat(jdbc.queryForObject("""
                select count(*) from device_dead_letters
                where coalesce(payload, '') like ? or coalesce(error_type, '') like ? or coalesce(dedup_key, '') like ?
                """, Integer.class, "%" + uid + "%", "%" + uid + "%", "%" + uid + "%")).isZero();
    }

    @Test
    void scanWithoutAValidIdKeepsNoFreeTextAndIsNotHashed() {
        String topic = Topics.of(newDeviceId(), Channel.SCAN);

        deadLetters.save(topic, "{\"messageId\":\"" + CODE + "\",\"code\":\"" + CODE + "\"}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");

        Map<String, Object> row = jdbc.queryForMap("select * from device_dead_letters where topic = ?", topic);
        assertThat(row.get("dedup_key")).isNull();
        assertThat(row.get("message_id")).isNull();
        assertThat(row.get("payload")).isEqualTo("{}");
        assertThat(codeOccurrences()).isZero();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void unreadableScanIsKeptWithoutPayloadAndTheCodeIsNotLogged(CapturedOutput output) {
        String topic = Topics.of(newDeviceId(), Channel.SCAN);
        String payload = "{\"code\":\"" + CODE + "\"";

        assertThat(router.route(topic, payload)).isFalse();
        deadLetters.save(topic, payload, DeadLetterStore.Reason.INVALID_PAYLOAD, null);

        Map<String, Object> row = jdbc.queryForMap("select * from device_dead_letters where topic = ?", topic);
        assertThat(row.get("reason")).isEqualTo("INVALID_PAYLOAD");
        assertThat(row.get("payload")).isNull();
        assertThat(codeOccurrences()).isZero();
        assertThat(output.getAll()).doesNotContain(CODE);
    }

    @Test
    void eventKeepsOnlyTheFieldsTheHandlerReads() {
        UUID tamperId = UUID.randomUUID();
        UUID modeId = UUID.randomUUID();
        String topic = Topics.of(newDeviceId(), Channel.EVENTS);

        deadLetters.save(topic, "{\"messageId\":\"" + tamperId + "\",\"type\":\"TAMPER\",\"detail\":\"secret\","
                + "\"occurredAt\":\"2026-11-12T10:00:00Z\",\"note\":\"x\",\"slot\":{\"nested\":1}}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.NullPointerException");
        deadLetters.save(topic, "{\"messageId\":\"" + modeId + "\",\"type\":\"MODE_CHANGED\",\"detail\":\"DEGRADED\"}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.NullPointerException");

        assertThat(rowFor(tamperId).get("payload")).isEqualTo("{\"messageId\":\"" + tamperId
                + "\",\"type\":\"TAMPER\",\"occurredAt\":\"2026-11-12T10:00:00Z\"}");
        assertThat(rowFor(modeId).get("payload")).isEqualTo("{\"messageId\":\"" + modeId
                + "\",\"type\":\"MODE_CHANGED\",\"detail\":\"DEGRADED\"}");
    }

    @Test
    void eventKeepsTheLateFlagAndThePreviousModeForAReplay() {
        UUID modeId = UUID.randomUUID();
        String topic = Topics.of(newDeviceId(), Channel.EVENTS);

        deadLetters.save(topic, "{\"messageId\":\"" + modeId + "\",\"type\":\"MODE_CHANGED\",\"detail\":\"ONLINE\","
                + "\"previousMode\":\"DEGRADED\",\"late\":true,\"other\":{\"nested\":1}}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.NullPointerException");

        assertThat(rowFor(modeId).get("payload")).isEqualTo("{\"messageId\":\"" + modeId
                + "\",\"type\":\"MODE_CHANGED\",\"late\":true,\"previousMode\":\"DEGRADED\",\"detail\":\"ONLINE\"}");
    }

    @Test
    void ackDropsTheFreeTextReason() {
        UUID messageId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();

        deadLetters.save(Topics.of(newDeviceId(), Channel.ACKS), "{\"messageId\":\"" + messageId + "\",\"commandId\":\""
                + commandId + "\",\"status\":\"REJECTED\",\"reason\":\"anything\"}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");

        assertThat(rowFor(messageId).get("payload")).isEqualTo("{\"messageId\":\"" + messageId + "\",\"commandId\":\""
                + commandId + "\",\"status\":\"REJECTED\"}");
    }

    @Test
    void statusKeepsTheSnapshotWithTypedSensorValuesOnly() {
        String topic = Topics.of(newDeviceId(), Channel.STATUS);

        deadLetters.save(topic, "{\"online\":true,\"at\":\"2026-11-12T10:00:00Z\",\"extra\":1,\"slots\":["
                + "{\"slot\":1,\"doorOpen\":true,\"keyPresent\":\"yes\",\"note\":\"x\"},"
                + "{\"slot\":\"2\",\"doorOpen\":false,\"keyPresent\":{\"nested\":true}}]}",
                DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");

        Map<String, Object> row = jdbc.queryForMap("select * from device_dead_letters where topic = ?", topic);
        assertThat(row.get("payload")).isEqualTo("{\"online\":true,\"at\":\"2026-11-12T10:00:00Z\","
                + "\"slots\":[{\"slot\":1,\"doorOpen\":true},{\"doorOpen\":false}]}");
    }

    @Test
    void nullAndInvalidPayloadsAreKeptWithoutContentAndCountedOnce() {
        String topic = Topics.of(newDeviceId(), Channel.EVENTS);

        deadLetters.save(topic, "null", DeadLetterStore.Reason.INVALID_PAYLOAD, null);
        deadLetters.save(topic, "null", DeadLetterStore.Reason.INVALID_PAYLOAD, null);
        deadLetters.save(topic, "not json", DeadLetterStore.Reason.INVALID_PAYLOAD, null);

        assertThat(jdbc.queryForList("select attempts from device_dead_letters where topic = ? order by attempts",
                Integer.class, topic)).containsExactly(1, 2);
        assertThat(jdbc.queryForObject("select count(*) from device_dead_letters where topic = ? and payload is not null",
                Integer.class, topic)).isZero();
    }

    @Test
    void sameMessageFailingAgainUpdatesTheExistingRow() {
        UUID messageId = UUID.randomUUID();
        String topic = Topics.of(newDeviceId(), Channel.EVENTS);
        String payload = "{\"messageId\":\"" + messageId + "\",\"type\":\"TAMPER\"}";

        deadLetters.save(topic, payload, DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.NullPointerException");
        deadLetters.save(topic, payload, DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");

        assertThat(jdbc.queryForObject("select count(*) from device_dead_letters where message_id = ?",
                Integer.class, messageId)).isEqualTo(1);
        Map<String, Object> row = rowFor(messageId);
        assertThat(row.get("attempts")).isEqualTo(2);
        assertThat(row.get("error_type")).isEqualTo("java.lang.IllegalStateException");
    }

    @Test
    void deadLetterSurvivesTheRollbackOfTheSurroundingTransaction() {
        UUID messageId = UUID.randomUUID();
        String payload = "{\"messageId\":\"" + messageId + "\",\"type\":\"TAMPER\"}";

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            deadLetters.save(Topics.of(newDeviceId(), Channel.EVENTS), payload,
                    DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");
            throw new IllegalStateException("handler failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(rowFor(messageId).get("reason")).isEqualTo("PROCESSING_FAILED");
    }

    @Test
    void storedEventCanBeReplayedOnceWithItsOriginalId() throws Exception {
        Setup setup = setupAroundNow();
        UUID messageId = UUID.randomUUID();
        String topic = Topics.of(setup.deviceId(), Channel.EVENTS);
        String payload = "{\"messageId\":\"" + messageId + "\",\"type\":\"TAMPER\",\"detail\":\"opened\"}";
        //events from the box are recorded with their delivery flags, through this overload
        doThrow(new IllegalStateException("unexpected bug")).doCallRealMethod()
                .when(recorder).record(any(), any(), any(), any(com.smartkey.device.protocol.EventMessage.class));

        //the handler fails, its transaction rolls back together with the processed id
        assertThatThrownBy(() -> router.route(topic, payload)).isInstanceOf(IllegalStateException.class);
        assertThat(processedCount(messageId)).isZero();
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.TAMPER);
        deadLetters.save(topic, payload, DeadLetterStore.Reason.PROCESSING_FAILED, "java.lang.IllegalStateException");

        //a manual replay of the stored copy is applied once, a second replay is a duplicate
        String stored = (String) rowFor(messageId).get("payload");
        assertThat(router.route(topic, stored)).isTrue();
        assertThat(router.route(topic, stored)).isTrue();

        assertThat(processedCount(messageId)).isEqualTo(1);
        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.TAMPER);
    }

    @Test
    void permanentFailureOfAKnownBoxAlertsTheOwnerOnlyOncePerHour() throws Exception {
        Setup setup = setupAroundNow();
        String topic = Topics.of(setup.deviceId(), Channel.EVENTS);

        deadLetters.alertOwner(topic);
        deadLetters.alertOwner(topic);
        deadLetters.alertOwner(Topics.of(setup.deviceId(), Channel.SCAN));

        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.DEVICE_MESSAGE_REJECTED);
        String body = jdbc.queryForObject("select n.body from owner_notifications n join key_boxes b on b.owner_id = n.owner_id "
                + "where b.id = ? and n.category = 'DEVICE_DEVICE_MESSAGE_REJECTED'", String.class, UUID.fromString(setup.keyBoxId()));
        assertThat(body).contains("păstrat pentru investigare");
    }

    @Test
    void alertComesBackAfterTheQuietHour() throws Exception {
        Setup setup = setupAroundNow();
        String topic = Topics.of(setup.deviceId(), Channel.EVENTS);
        deadLetters.alertOwner(topic);
        jdbc.update("update device_events set received_at = received_at - interval '2 hours' where key_box_id = ? "
                + "and type = 'DEVICE_MESSAGE_REJECTED'", UUID.fromString(setup.keyBoxId()));

        deadLetters.alertOwner(topic);

        assertThat(eventTypesOf(setup).stream().filter(type -> type == EventType.DEVICE_MESSAGE_REJECTED)).hasSize(2);
    }

    @Test
    void unknownDeviceOrTopicCreatesNoAlert() {
        deadLetters.alertOwner(Topics.of("box-that-is-not-registered", Channel.EVENTS));
        deadLetters.alertOwner("not/a/smartkey/topic");

        assertThat(jdbc.queryForObject("select count(*) from device_events where type = 'DEVICE_MESSAGE_REJECTED' "
                + "and received_at > now() - interval '1 minute' and key_box_id not in (select id from key_boxes)",
                Integer.class)).isZero();
    }

    private Map<String, Object> rowFor(UUID messageId) {
        return jdbc.queryForMap("select * from device_dead_letters where message_id = ?", messageId);
    }

    private int processedCount(UUID messageId) {
        return jdbc.queryForObject("select count(*) from processed_messages where message_id = ?", Integer.class, messageId);
    }

    private int codeOccurrences() {
        return jdbc.queryForObject("""
                select count(*) from device_dead_letters
                where coalesce(payload, '') like ? or coalesce(error_type, '') like ? or coalesce(dedup_key, '') like ?
                """, Integer.class, "%" + CODE + "%", "%" + CODE + "%", "%" + CODE + "%");
    }
}
