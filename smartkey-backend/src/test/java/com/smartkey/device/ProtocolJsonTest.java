package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.domain.OfflineCodeKind;
import com.smartkey.device.protocol.SyncCodeEntry;
import com.smartkey.device.protocol.AckMessage;
import com.smartkey.device.protocol.AckStatus;
import com.smartkey.device.protocol.CommandMessage;
import com.smartkey.device.protocol.EventMessage;
import com.smartkey.device.protocol.ScanMessage;
import com.smartkey.device.protocol.ScanType;
import com.smartkey.device.protocol.SlotSnapshot;
import com.smartkey.device.protocol.StatusMessage;

//same settings as the mapper of spring boot
class ProtocolJsonTest {

    private final ObjectMapper mapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @Test
    void readsAScan() throws Exception {
        UUID id = UUID.randomUUID();
        ScanMessage scan = mapper.readValue(
                "{\"messageId\":\"" + id + "\",\"slot\":2,\"code\":\"123456\",\"scannedAt\":\"2026-11-12T10:00:00Z\"}",
                ScanMessage.class);

        assertThat(scan.messageId()).isEqualTo(id);
        assertThat(scan.slot()).isEqualTo(2);
        assertThat(scan.code()).isEqualTo("123456");
        assertThat(scan.scannedAt()).isEqualTo(Instant.parse("2026-11-12T10:00:00Z"));
    }

    @Test
    void scanWithoutMessageIdIsRefused() {
        assertThatThrownBy(() -> mapper.readValue("{\"slot\":1,\"code\":\"123456\"}", ScanMessage.class))
                .hasMessageContaining("messageId");
    }

    @Test
    void scanWithoutATypeIsACodeScanAndAnUnknownFieldIsIgnored() throws Exception {
        ScanMessage scan = mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"slot\":1,\"code\":\"123456\",\"uid\":\"04A1B2C3\",\"future\":true}", ScanMessage.class);

        assertThat(scan.type()).isEqualTo(ScanType.CODE);
        assertThat(scan.isCard()).isFalse();
        assertThat(scan.code()).isEqualTo("123456");
        //the four argument form used before cards existed is still a code scan
        assertThat(new ScanMessage(UUID.randomUUID(), 1, "123456", Instant.now()).type()).isEqualTo(ScanType.CODE);
    }

    @Test
    void readsACardScanWithoutACode() throws Exception {
        UUID id = UUID.randomUUID();
        ScanMessage scan = mapper.readValue("{\"messageId\":\"" + id + "\",\"type\":\"RFID\",\"slot\":2,"
                + "\"uid\":\"04A1B2C3\",\"scannedAt\":\"2026-11-21T10:00:00Z\"}", ScanMessage.class);

        assertThat(scan.isCard()).isTrue();
        assertThat(scan.uid()).isEqualTo("04A1B2C3");
        assertThat(scan.code()).isNull();
        assertThat(scan.slot()).isEqualTo(2);
    }

    @Test
    void cardScanWithoutAUidAndUnknownTypeAreRefused() {
        assertThatThrownBy(() -> mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"RFID\",\"slot\":1}", ScanMessage.class)).hasMessageContaining("uid");
        assertThatThrownBy(() -> mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"RFID\",\"slot\":1,\"uid\":\" \"}", ScanMessage.class)).hasMessageContaining("uid");
        assertThatThrownBy(() -> mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"NFC\",\"slot\":1,\"uid\":\"04A1B2C3\"}", ScanMessage.class))
                .isInstanceOf(com.fasterxml.jackson.databind.exc.InvalidFormatException.class);
        assertThatThrownBy(() -> mapper.readValue("{\"messageId\":\"" + UUID.randomUUID() + "\",\"slot\":1}", ScanMessage.class))
                .hasMessageContaining("code");
    }

    @Test
    void theTextOfAScanNeverContainsTheCodeOrTheUid() {
        ScanMessage code = new ScanMessage(UUID.randomUUID(), 1, "918273", Instant.now());
        ScanMessage card = new ScanMessage(UUID.randomUUID(), ScanType.RFID, 1, null, "04A1B2C3", Instant.now());

        assertThat(code.toString()).doesNotContain("918273");
        assertThat(card.toString()).doesNotContain("04A1B2C3").contains("RFID");
    }

    @Test
    void staffUnlockCommandCarriesTheSourceAndNoPhase() throws Exception {
        UUID id = UUID.randomUUID();
        String json = mapper.writeValueAsString(CommandMessage.staffUnlock(id, 1, Instant.parse("2026-11-21T10:00:00Z"),
                Instant.parse("2026-11-21T10:01:30Z")));

        assertThat(json).contains("\"type\":\"UNLOCK\"").contains("\"source\":\"STAFF\"").doesNotContain("phase");
    }

    @Test
    void readsAnAckAndIgnoresUnknownFields() throws Exception {
        UUID message = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        AckMessage ack = mapper.readValue("{\"messageId\":\"" + message + "\",\"commandId\":\"" + command
                + "\",\"status\":\"REJECTED\",\"reason\":\"expired\",\"future\":1}", AckMessage.class);

        assertThat(ack.commandId()).isEqualTo(command);
        assertThat(ack.status()).isEqualTo(AckStatus.REJECTED);
        assertThat(ack.reason()).isEqualTo("expired");
    }

    @Test
    void readsAnEventOfTheWholeBoxWithoutSlot() throws Exception {
        EventMessage event = mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"TAMPER\",\"detail\":\"opened\"}", EventMessage.class);

        assertThat(event.type()).isEqualTo(EventType.TAMPER);
        assertThat(event.slot()).isNull();
    }

    @Test
    void unknownEventTypeIsRefused() {
        assertThatThrownBy(() -> mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"EXPLODED\"}", EventMessage.class)).isInstanceOf(Exception.class);
    }

    @Test
    void lastWillIsAnOfflineStatus() throws Exception {
        StatusMessage status = mapper.readValue("{\"online\":false}", StatusMessage.class);

        assertThat(status.online()).isFalse();
        assertThat(status.mode()).isNull();
    }

    @Test
    void readsAHeartbeat() throws Exception {
        StatusMessage status = mapper.readValue(
                "{\"online\":true,\"firmware\":\"1.2.0\",\"mode\":\"DEGRADED\"}", StatusMessage.class);

        assertThat(status.online()).isTrue();
        assertThat(status.firmware()).isEqualTo("1.2.0");
        assertThat(status.mode()).isEqualTo(KeyBoxMode.DEGRADED);
        assertThat(status.slots()).isNull();
    }

    @Test
    void readsAConnectStatusWithASensorSnapshot() throws Exception {
        StatusMessage status = mapper.readValue("{\"online\":true,\"firmware\":\"1.2.0\",\"mode\":\"ONLINE\","
                + "\"at\":\"2026-11-12T10:00:00Z\",\"slots\":[{\"slot\":1,\"doorOpen\":false,\"keyPresent\":true,"
                + "\"future\":1},{\"slot\":2,\"doorOpen\":null}]}", StatusMessage.class);

        assertThat(status.at()).isEqualTo(Instant.parse("2026-11-12T10:00:00Z"));
        assertThat(status.slots()).containsExactly(new SlotSnapshot(1, false, true), new SlotSnapshot(2, null, null));
    }

    @Test
    void snapshotThatIsNotAListIsRefused() {
        assertThatThrownBy(() -> mapper.readValue("{\"online\":true,\"slots\":5}", StatusMessage.class))
                .isInstanceOf(Exception.class);
    }

    @Test
    void unlockCommandHasNoReason() throws Exception {
        Instant now = Instant.parse("2026-11-12T10:00:00Z");
        CommandMessage unlock = CommandMessage.unlock(UUID.randomUUID(), 1, AccessPhase.ARRIVAL, now, now.plusSeconds(30));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(unlock));

        assertThat(json.get("type").asText()).isEqualTo("UNLOCK");
        assertThat(json.get("phase").asText()).isEqualTo("ARRIVAL");
        assertThat(json.get("expiresAt").asText()).isEqualTo("2026-11-12T10:00:30Z");
        assertThat(json.has("reason")).isFalse();
    }

    @Test
    void syncCodesCommandCarriesTheListAndNoPin() throws Exception {
        Instant now = Instant.parse("2026-11-20T10:00:00Z");
        UUID codeRef = UUID.randomUUID();
        var entry = new SyncCodeEntry(codeRef, 1, OfflineCodeKind.BACKUP, SyncCodeEntry.ALGORITHM, 120000,
                "c2FsdA==", "aGFzaA==", now, now.plusSeconds(3600));
        CommandMessage sync = CommandMessage.syncCodes(UUID.randomUUID(), 7, List.of(entry), now, now.plusSeconds(90));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(sync));

        assertThat(json.get("type").asText()).isEqualTo("SYNC_CODES");
        assertThat(json.get("version").asLong()).isEqualTo(7);
        assertThat(json.has("slot")).isFalse();
        JsonNode code = json.get("codes").get(0);
        assertThat(code.get("codeRef").asText()).isEqualTo(codeRef.toString());
        assertThat(code.get("slot").asInt()).isEqualTo(1);
        assertThat(code.get("kind").asText()).isEqualTo("BACKUP");
        assertThat(code.get("algorithm").asText()).isEqualTo("PBKDF2-HMAC-SHA256");
        assertThat(code.get("iterations").asInt()).isEqualTo(120000);
        assertThat(code.get("salt").asText()).isEqualTo("c2FsdA==");
        assertThat(code.get("hash").asText()).isEqualTo("aGFzaA==");
        assertThat(code.get("validUntil").asText()).isEqualTo("2026-11-20T11:00:00Z");
        assertThat(code.has("pin")).isFalse();
        assertThat(code.has("code")).isFalse();
    }

    @Test
    void unlockCommandHasNoSyncFields() throws Exception {
        Instant now = Instant.parse("2026-11-12T10:00:00Z");
        JsonNode json = mapper.readTree(mapper.writeValueAsString(
                CommandMessage.unlock(UUID.randomUUID(), 1, AccessPhase.ARRIVAL, now, now.plusSeconds(30))));

        assertThat(json.has("version")).isFalse();
        assertThat(json.has("codes")).isFalse();
    }

    @Test
    void readsAnOfflineCodeUsedEvent() throws Exception {
        UUID codeRef = UUID.randomUUID();
        EventMessage event = mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"OFFLINE_CODE_USED\",\"slot\":2,\"occurredAt\":\"2026-11-20T10:00:00Z\","
                + "\"codeRef\":\"" + codeRef + "\",\"outcome\":\"GRANTED\",\"syncVersion\":7,\"future\":1}",
                EventMessage.class);

        assertThat(event.type()).isEqualTo(EventType.OFFLINE_CODE_USED);
        assertThat(event.slot()).isEqualTo(2);
        assertThat(event.codeRef()).isEqualTo(codeRef);
        assertThat(event.outcome()).isEqualTo("GRANTED");
        assertThat(event.syncVersion()).isEqualTo(7L);
    }

    @Test
    void oldEventsWithoutTheNewFieldsStillParse() throws Exception {
        EventMessage event = mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"DOOR_OPENED\",\"slot\":1}", EventMessage.class);

        assertThat(event.codeRef()).isNull();
        assertThat(event.outcome()).isNull();
        assertThat(event.syncVersion()).isNull();
        assertThat(event.late()).isNull();
        assertThat(event.deliveredLate()).isFalse();
        assertThat(event.previousMode()).isNull();
    }

    @Test
    void readsTheLateFlagAndThePreviousModeOfAModeChange() throws Exception {
        EventMessage event = mapper.readValue("{\"messageId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"MODE_CHANGED\",\"occurredAt\":\"2026-12-02T10:00:00Z\",\"detail\":\"DEGRADED\","
                + "\"previousMode\":\"ONLINE\",\"late\":true}", EventMessage.class);

        assertThat(event.deliveredLate()).isTrue();
        assertThat(event.previousMode()).isEqualTo("ONLINE");
    }

    //the exact text of the firmware: no slot, no voltage, detail null and the late flag
    private EventMessage readsPowerEvent(String type, boolean late) throws Exception {
        UUID id = UUID.randomUUID();
        EventMessage event = mapper.readValue("{\"messageId\":\"" + id + "\",\"type\":\"" + type
                + "\",\"occurredAt\":\"2026-12-15T10:00:00Z\",\"detail\":null,\"late\":" + late + "}",
                EventMessage.class);
        assertThat(event.messageId()).isEqualTo(id);
        assertThat(event.slot()).isNull();
        assertThat(event.detail()).isNull();
        assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-15T10:00:00Z"));
        assertThat(event.deliveredLate()).isEqualTo(late);
        return event;
    }

    @Test
    void readsThePowerLostEventOfTheFirmware() throws Exception {
        assertThat(readsPowerEvent("POWER_LOST", false).type()).isEqualTo(EventType.POWER_LOST);
        assertThat(readsPowerEvent("POWER_LOST", true).type()).isEqualTo(EventType.POWER_LOST);
    }

    @Test
    void readsThePowerRestoredEventOfTheFirmware() throws Exception {
        assertThat(readsPowerEvent("POWER_RESTORED", false).type()).isEqualTo(EventType.POWER_RESTORED);
        assertThat(readsPowerEvent("POWER_RESTORED", true).type()).isEqualTo(EventType.POWER_RESTORED);
    }

    @Test
    void readsTheBatteryLowEventOfTheFirmware() throws Exception {
        assertThat(readsPowerEvent("BATTERY_LOW", false).type()).isEqualTo(EventType.BATTERY_LOW);
        assertThat(readsPowerEvent("BATTERY_LOW", true).type()).isEqualTo(EventType.BATTERY_LOW);
    }

    @Test
    void denyCommandHasReasonAndNoPhase() throws Exception {
        Instant now = Instant.parse("2026-11-12T10:00:00Z");
        CommandMessage deny = CommandMessage.deny(UUID.randomUUID(), 2, "LOCKED_OUT", now, now.plusSeconds(30));

        JsonNode json = mapper.readTree(mapper.writeValueAsString(deny));

        assertThat(json.get("type").asText()).isEqualTo("DENY");
        assertThat(json.get("reason").asText()).isEqualTo("LOCKED_OUT");
        assertThat(json.has("phase")).isFalse();
    }
}
