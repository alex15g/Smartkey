package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.EventType;
import com.smartkey.simulator.SimulatedKeyBox;

//CT13, the whole offline path over a real broker: the box stores the list, loses the link, opens with a backup code
//on its own, comes back and the backend learns about it exactly once
class DegradedOfflineFlowIntegrationTest extends DegradedBrokerTestSupport {

    @Test
    void boxStoresTheListOpensOfflineAndTheReportIsIngestedOnceAfterTheReconnect() throws Exception {
        Setup setup = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());
        SimulatedKeyBox box = simulatedBox(setup);
        box.connect();
        eventually(() -> assertThat(boxOf(setup).isOnline()).isTrue());

        //the owner creates a code while the box is online, the verification data crosses the broker
        MvcResult created = createCode(setup, "{\"label\":\"guest door\"}").andExpect(status().isCreated()).andReturn();
        String pin = readField(created, "code");
        String codeId = readField(created, "id");
        eventually(() -> {
            assertThat(box.describe()).contains("codes=1").contains("codesVersion=1");
            assertThat(boxOf(setup).getSyncedCodesVersion()).isEqualTo(1);
        });
        listCodes(setup).andExpect(jsonPath("$[0].synced").value(true));
        String wire = String.join("\n", line.commands());
        assertThat(wire).contains("SYNC_CODES").contains(codeId).doesNotContain(pin);

        //the link drops without a goodbye, the broker sends the last will and the backend marks the box offline
        box.crash();
        eventually(() -> assertThat(boxOf(setup).isOnline()).isFalse());
        assertThat(box.offlineScan(1, wrongPin(pin))).isFalse();
        assertThat(box.offlineScan(1, pin)).isTrue();
        assertThat(box.offlineScan(1, pin)).isFalse();
        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isZero();
        assertThat(codeRow(codeId).get("used_at")).isNull();

        //the box comes back: the kept report goes first, then the status, and the new list drops the used code
        box.connect();
        eventually(() -> {
            assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isEqualTo(1);
            assertThat(box.describe()).contains("codes=0").contains("codesVersion=2");
            assertThat(boxOf(setup).getSyncedCodesVersion()).isEqualTo(2);
        });

        Map<String, Object> row = codeRow(codeId);
        assertThat(row.get("used_at")).isNotNull();
        assertThat(row.get("needs_review")).isEqualTo(true);
        assertThat(countEvents(setup, EventType.BACKUP_CODE_USED)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and type = 'OFFLINE_CODE_USED' "
                + "and detail is null and slot_number = 1", Integer.class, UUID.fromString(setup.keyBoxId()))).isEqualTo(1);
        List<Map<String, Object>> attempts = jdbc.queryForList(
                "select source, outcome, cabin_id from access_attempts where offline_code_id = ?", UUID.fromString(codeId));
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).get("source")).isEqualTo("OFFLINE");
        assertThat(attempts.get(0).get("outcome")).isEqualTo("GRANTED");
        assertThat(attempts.get(0).get("cabin_id").toString()).isEqualTo(setup.cabinId());
        assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(1);
        assertThat(auditDetails(setup, "BACKUP_CODE_USED")).hasSize(1).allSatisfy(detail ->
                assertThat(detail).contains("inWindow=true").contains("afterRevocation=false").doesNotContain(pin));
        listCodes(setup).andExpect(jsonPath("$[0].status").value("USED")).andExpect(jsonPath("$[0].needsReview").value(true));
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);
        assertThat(deadLetters(setup)).isZero();

        //replays of the report, with the same and with a new message id, over the broker
        eventually(() -> assertThat(line.reports()).hasSize(1));
        String report = line.reports().get(0);
        ObjectNode again = (ObjectNode) objectMapper.readTree(report);
        line.publishRaw("events", report);
        again.put("messageId", UUID.randomUUID().toString());
        line.publishRaw("events", again.toString());
        awaitHandled(line, setup);

        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isEqualTo(1);
        assertThat(countEvents(setup, EventType.BACKUP_CODE_USED)).isEqualTo(1);
        assertThat(countEvents(setup, EventType.DEVICE_MESSAGE_REJECTED)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from access_attempts where offline_code_id = ?", Integer.class,
                UUID.fromString(codeId))).isEqualTo(1);
        assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(1);
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);
        assertThat(box.offlineScan(1, pin)).isFalse();
    }

    @Test
    void anOfflineBoxGetsTheListWhenItConnectsAndConfirmsIt() throws Exception {
        Setup setup = newSetup();
        BoxLine line = new BoxLine(setup.deviceId());
        MvcResult created = createCode(setup, "{}").andExpect(status().isCreated()).andReturn();
        String pin = readField(created, "code");
        String codeId = readField(created, "id");

        //nothing is queued for a box that was never online, the owner list shows the code as not confirmed
        assertThat(syncsOf(setup)).isEmpty();
        listCodes(setup).andExpect(jsonPath("$[0].synced").value(false));

        SimulatedKeyBox box = simulatedBox(setup);
        box.connect();

        eventually(() -> {
            assertThat(box.describe()).contains("codes=1").contains("codesVersion=1");
            assertThat(boxOf(setup).getSyncedCodesVersion()).isEqualTo(1);
        });
        assertThat(syncsOf(setup)).hasSize(1);
        JsonNode sent = objectMapper.readTree(line.commands().stream().filter(c -> c.contains("SYNC_CODES")).findFirst().orElseThrow());
        assertThat(sent.get("codes")).hasSize(1);
        assertThat(sent.get("codes").get(0).get("codeRef").asText()).isEqualTo(codeId);
        assertThat(sent.get("codes").get(0).has("code")).isFalse();
        assertThat(String.join("\n", line.commands())).doesNotContain(pin);
        //a later heartbeat of a box that confirmed the list does not queue another one
        line.status("{\"online\":true,\"mode\":\"ONLINE\"}");
        awaitHandled(line, setup);
        assertThat(syncsOf(setup)).hasSize(1);
    }

    private String wrongPin(String pin) {
        return "00000000".equals(pin) ? "11111111" : "00000000";
    }
}
