package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.OfflineDoorCheck;

//stage 7b follow-up: a door opened while the box was offline must follow a backup code report of the same slot,
//the late journal is replayed the way the firmware sends it after a reconnect
class OfflineDoorMatchingIntegrationTest extends DeviceTestSupport {

    @Autowired
    private OfflineDoorCheck offlineDoors;

    //the offline period of every test starts here, well before the reconnect
    private final Instant start = Instant.now().minus(30, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);

    @Test
    void anOpeningAfterAReportedBackupCodeRaisesNoAlert() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);

        mode(setup, "DEGRADED", "ONLINE", start);
        codeReport(setup, codeId, start.plusSeconds(10), 1L);
        door(setup, start.plusSeconds(20));
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(120));

        assertThat(unauthorized(setup)).isEmpty();
        Map<String, Object> opening = doorRow(setup, start.plusSeconds(20));
        assertThat(opening.get("offline_check")).isEqualTo("MATCHED");
        assertThat(opening.get("matched_event_id")).isEqualTo(reportEventId(setup));
        assertThat(notificationCount(setup, "DEVICE_UNAUTHORIZED_DOOR_OPEN")).isZero();
        assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.ONLINE);
    }

    @Test
    void anOpeningWithoutACodeIsAlertedOnceWithItsOwnTimeWhenTheBoxIsBackOnline() throws Exception {
        Setup setup = setupAroundNow();
        mode(setup, "DEGRADED", "ONLINE", start);
        door(setup, start.plusSeconds(40));

        //the journal is not finished yet, a report for this opening may still come
        assertThat(unauthorized(setup)).isEmpty();
        assertThat(doorRow(setup, start.plusSeconds(40)).get("offline_check")).isEqualTo("PENDING");

        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(300));

        List<Map<String, Object>> alerts = unauthorized(setup);
        assertThat(alerts).hasSize(1);
        assertThat(((Timestamp) alerts.get(0).get("occurred_at")).toInstant()).isEqualTo(start.plusSeconds(40));
        assertThat(alerts.get(0).get("detail")).isEqualTo("OFFLINE");
        assertThat(alerts.get(0).get("slot_number")).isEqualTo(1);
        assertThat(doorRow(setup, start.plusSeconds(40)).get("offline_check")).isEqualTo("ALERTED");
        String body = jdbc.queryForObject("select body from owner_notifications where owner_id = ? and category = ?",
                String.class, boxOf(setup).getOwnerId(), "DEVICE_UNAUTHORIZED_DOOR_OPEN");
        assertThat(body).contains("fără conexiune").contains(start.plusSeconds(40).toString());

        //a second reconnect and the safety net do not alert the same opening again
        mode(setup, "DEGRADED", "ONLINE", start.plusSeconds(400));
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(500));
        jdbc.update("update device_events set received_at = received_at - interval '1 hour' where key_box_id = ?",
                UUID.fromString(setup.keyBoxId()));
        offlineDoors.alertOverdue();
        assertThat(unauthorized(setup)).hasSize(1);
        assertThat(notificationCount(setup, "DEVICE_UNAUTHORIZED_DOOR_OPEN")).isEqualTo(1);
    }

    @Test
    void oneCodeJustifiesOnlyOneOpening() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);

        mode(setup, "DEGRADED", "ONLINE", start);
        codeReport(setup, codeId, start.plusSeconds(10), 1L);
        door(setup, start.plusSeconds(20));
        door(setup, start.plusSeconds(60));
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(120));

        List<Map<String, Object>> alerts = unauthorized(setup);
        assertThat(alerts).hasSize(1);
        assertThat(((Timestamp) alerts.get(0).get("occurred_at")).toInstant()).isEqualTo(start.plusSeconds(60));
        assertThat(doorRow(setup, start.plusSeconds(20)).get("offline_check")).isEqualTo("MATCHED");
        assertThat(doorRow(setup, start.plusSeconds(60)).get("offline_check")).isEqualTo("ALERTED");
    }

    @Test
    void oneCodeJustifiesOnlyOneOpeningWhenTheOpeningsArriveFirst() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);

        mode(setup, "DEGRADED", "ONLINE", start);
        door(setup, start.plusSeconds(20));
        door(setup, start.plusSeconds(60));
        codeReport(setup, codeId, start.plusSeconds(10), 1L);
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(120));

        List<Map<String, Object>> alerts = unauthorized(setup);
        assertThat(alerts).hasSize(1);
        assertThat(((Timestamp) alerts.get(0).get("occurred_at")).toInstant()).isEqualTo(start.plusSeconds(60));
        assertThat(doorRow(setup, start.plusSeconds(20)).get("offline_check")).isEqualTo("MATCHED");
    }

    @Test
    void anOpeningThatArrivesBeforeItsCodeReportInTheSameBatchIsStillMatched() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);

        mode(setup, "DEGRADED", "ONLINE", start);
        door(setup, start.plusSeconds(20));
        codeReport(setup, codeId, start.plusSeconds(10), 1L);
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(120));

        assertThat(unauthorized(setup)).isEmpty();
        assertThat(doorRow(setup, start.plusSeconds(20)).get("offline_check")).isEqualTo("MATCHED");
    }

    @Test
    void aCodeUsedAfterTheOpeningOrOutsideTheWindowDoesNotJustifyIt() throws Exception {
        Setup setup = setupAroundNow();
        String later = createBackupCode(setup);
        String tooEarly = createBackupCode(setup);

        mode(setup, "DEGRADED", "ONLINE", start);
        codeReport(setup, tooEarly, start.plusSeconds(10), 1L);
        //the window is two minutes and inclusive, this opening is one second outside it
        door(setup, start.plusSeconds(131));
        door(setup, start.plusSeconds(200));
        codeReport(setup, later, start.plusSeconds(210), 2L);
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(400));

        assertThat(unauthorized(setup)).hasSize(2);
    }

    @Test
    void theWindowBoundaryOfTwoMinutesStillMatches() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);

        mode(setup, "DEGRADED", "ONLINE", start);
        codeReport(setup, codeId, start.plusSeconds(10), 1L);
        door(setup, start.plusSeconds(130));
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(400));

        assertThat(unauthorized(setup)).isEmpty();
    }

    @Test
    void aCodeOfAnotherSlotDoesNotJustifyTheOpening() throws Exception {
        Setup setup = setupAroundNow();
        assignSlot(setup.token(), setup.keyBoxId(), 2, createCabin(setup.token()));
        String slotTwo = readField(mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/slots/2/backup-codes")
                        .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}")).andExpect(status().isCreated()).andReturn(), "id");

        mode(setup, "DEGRADED", "ONLINE", start);
        codeReport(setup, slotTwo, start.plusSeconds(10), 1L, 2);
        door(setup, start.plusSeconds(20));
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(120));

        assertThat(unauthorized(setup)).hasSize(1);
    }

    @Test
    void aWaitingOpeningIsAlertedByTheSafetyNetWhenTheBoxNeverComesBackOnline() throws Exception {
        Setup setup = setupAroundNow();
        mode(setup, "DEGRADED", "ONLINE", start);
        door(setup, start.plusSeconds(20));

        //received just now, the wait of five minutes is not over yet
        offlineDoors.alertOverdue();
        assertThat(unauthorized(setup)).isEmpty();

        jdbc.update("update device_events set received_at = received_at - interval '6 minutes' where key_box_id = ?",
                UUID.fromString(setup.keyBoxId()));
        offlineDoors.alertOverdue();
        assertThat(unauthorized(setup)).hasSize(1);
        offlineDoors.alertOverdue();
        assertThat(unauthorized(setup)).hasSize(1);
    }

    @Test
    void aNormalOnlineUnlockAfterAnOfflinePeriodRaisesNoAlert() throws Exception {
        Setup setup = setupAroundNow();
        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\"}");
        mode(setup, "DEGRADED", "ONLINE", start);
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(60));
        String code = issueCode(setup);

        scan(setup, code);
        sendAck(setup, latestCommand(setup).getId(), "OK");
        sendEvent(setup, EventType.DOOR_OPENED, 1);

        assertThat(unauthorized(setup)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and type = 'DOOR_OPENED' "
                + "and offline_check is null", Integer.class, UUID.fromString(setup.keyBoxId()))).isEqualTo(1);
    }

    @Test
    void anOnlineOpeningWithoutUnlockIsStillAlertedRightAwayWithoutTheOfflineWord() throws Exception {
        Setup setup = setupAroundNow();
        mode(setup, "DEGRADED", "ONLINE", start);
        mode(setup, "ONLINE", "DEGRADED", start.plusSeconds(60));

        sendEvent(setup, EventType.DOOR_OPENED, 1, start.plusSeconds(90));

        List<Map<String, Object>> alerts = unauthorized(setup);
        assertThat(alerts).hasSize(1);
        assertThat(alerts.get(0).get("detail")).isNull();
    }

    //heartbeat mode against mode changes

    @Test
    void anOlderHeartbeatDoesNotUndoANewerModeChange() throws Exception {
        Setup setup = setupAroundNow();
        Instant change = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        mode(setup, "DEGRADED", "ONLINE", change);

        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\",\"at\":\"" + change.minusSeconds(30) + "\"}");
        assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.DEGRADED);
        assertThat(boxOf(setup).isOnline()).isTrue();

        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\",\"at\":\"" + change.plusSeconds(30) + "\"}");
        assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.ONLINE);
        assertThat(boxOf(setup).getModeChangedAt()).isEqualTo(change.plusSeconds(30));
    }

    @Test
    void aLateModeChangeOlderThanTheKnownModeIsKeptAsHistoryOnly() throws Exception {
        Setup setup = setupAroundNow();
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\",\"at\":\"" + now + "\"}");

        mode(setup, "DEGRADED", "ONLINE", now.minusSeconds(120));

        assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.ONLINE);
        assertThat(eventTypesOf(setup)).contains(EventType.MODE_CHANGED);
    }

    @Test
    void aHeartbeatWithoutTimeCountsAsInformationOfItsArrival() throws Exception {
        Setup setup = setupAroundNow();
        mode(setup, "DEGRADED", "ONLINE", start);

        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\"}");

        assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.ONLINE);
    }

    //late and previousMode in the history

    @Test
    void lateAndPreviousModeAreStoredAndShownInTheEventHistory() throws Exception {
        Setup setup = setupAroundNow();
        mode(setup, "DEGRADED", "ONLINE", start);
        door(setup, start.plusSeconds(20));

        mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/events").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("DOOR_OPENED"))
                .andExpect(jsonPath("$[0].late").value(true))
                .andExpect(jsonPath("$[0].previousMode").doesNotExist())
                .andExpect(jsonPath("$[1].type").value("MODE_CHANGED"))
                .andExpect(jsonPath("$[1].detail").value("DEGRADED"))
                .andExpect(jsonPath("$[1].previousMode").value("ONLINE"))
                .andExpect(jsonPath("$[1].late").value(true));
    }

    @Test
    void missingOrUnknownOptionalFieldsAreStillAccepted() throws Exception {
        Setup setup = setupAroundNow();
        ObjectNode event = objectMapper.createObjectNode();
        event.put("messageId", UUID.randomUUID().toString());
        event.put("type", "MODE_CHANGED");
        event.put("detail", "DEGRADED");
        event.put("previousMode", "SOMETHING_ELSE");
        event.put("futureField", "ignored");
        event.put("occurredAt", start.toString());
        assertThat(router.route(Topics.of(setup.deviceId(), Channel.EVENTS), event.toString())).isTrue();
        sendEvent(setup, EventType.DOOR_CLOSED, 1, start.plusSeconds(5));

        mvc.perform(get("/api/key-boxes/" + setup.keyBoxId() + "/events").header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("DOOR_CLOSED"))
                .andExpect(jsonPath("$[0].late").value(false))
                .andExpect(jsonPath("$[1].type").value("MODE_CHANGED"))
                .andExpect(jsonPath("$[1].late").value(false))
                .andExpect(jsonPath("$[1].previousMode").doesNotExist());
        assertThat(boxOf(setup).getMode()).isEqualTo(KeyBoxMode.DEGRADED);
    }

    @Test
    void rowsWrittenBeforeTheMigrationReadAsNotLateAndWithoutPreviousMode() throws Exception {
        Setup setup = setupAroundNow();
        //the columns of the old schema only, like a row written before V44
        jdbc.update("insert into device_events (id, key_box_id, slot_number, type, occurred_at, received_at, detail) "
                        + "values (gen_random_uuid(), ?, null, 'MODE_CHANGED', now(), now(), 'DEGRADED')",
                UUID.fromString(setup.keyBoxId()));

        Map<String, Object> row = jdbc.queryForMap("select late, previous_mode, offline_check, matched_event_id "
                + "from device_events where key_box_id = ?", UUID.fromString(setup.keyBoxId()));
        assertThat(row.get("late")).isEqualTo(false);
        assertThat(row.get("previous_mode")).isNull();
        assertThat(row.get("offline_check")).isNull();
        assertThat(row.get("matched_event_id")).isNull();
        assertThat(jdbc.queryForObject("select column_default from information_schema.columns "
                + "where table_name = 'device_events' and column_name = 'late'", String.class)).isEqualTo("false");
    }

    //syncVersion of the report

    @Test
    void aReportFromAnOlderListIsAcceptedAndTheAuditSaysSo() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);
        createBackupCode(setup);
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);

        codeReport(setup, codeId, start.plusSeconds(10), 1L);

        assertThat(jdbc.queryForObject("select used_sync_version from offline_codes where id = ?", Long.class,
                UUID.fromString(codeId))).isEqualTo(1L);
        assertThat(auditDetails(setup)).hasSize(1).allSatisfy(detail -> assertThat(detail)
                .contains("syncVersion=1").contains("currentVersion=2").contains("olderList=true"));
        assertThat(jdbc.queryForObject("select needs_review from offline_codes where id = ?", Boolean.class,
                UUID.fromString(codeId))).isTrue();
    }

    @Test
    void aReportWithoutSyncVersionIsAcceptedAndTheAuditSaysItIsUnknown() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);

        codeReport(setup, codeId, start.plusSeconds(10), null);

        assertThat(jdbc.queryForObject("select used_sync_version from offline_codes where id = ?", Long.class,
                UUID.fromString(codeId))).isNull();
        assertThat(auditDetails(setup)).hasSize(1).allSatisfy(detail -> assertThat(detail)
                .contains("syncVersion=unknown").doesNotContain("olderList"));
    }

    @Test
    void aReportFromTheCurrentListIsNotMarkedAsOlder() throws Exception {
        Setup setup = setupAroundNow();
        String codeId = createBackupCode(setup);

        codeReport(setup, codeId, start.plusSeconds(10), 1L);

        assertThat(auditDetails(setup)).hasSize(1).allSatisfy(detail -> assertThat(detail)
                .contains("syncVersion=1").contains("currentVersion=1").contains("olderList=false"));
    }

    //messages as the firmware sends them after a reconnect

    private void mode(Setup setup, String mode, String previous, Instant at) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", "MODE_CHANGED");
        node.put("occurredAt", at.toString());
        node.put("detail", mode);
        node.put("previousMode", previous);
        node.put("late", true);
        route(setup, node);
    }

    private void door(Setup setup, Instant at) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", "DOOR_OPENED");
        node.put("slot", 1);
        node.put("occurredAt", at.toString());
        node.putNull("detail");
        node.put("late", true);
        route(setup, node);
    }

    private void codeReport(Setup setup, String codeId, Instant at, Long syncVersion) {
        codeReport(setup, codeId, at, syncVersion, 1);
    }

    private void codeReport(Setup setup, String codeId, Instant at, Long syncVersion, int slot) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", "OFFLINE_CODE_USED");
        node.put("slot", slot);
        node.put("occurredAt", at.toString());
        node.put("codeRef", codeId);
        node.put("outcome", "GRANTED");
        if (syncVersion != null) {
            node.put("syncVersion", syncVersion);
        }
        node.put("late", true);
        route(setup, node);
    }

    private void route(Setup setup, ObjectNode node) {
        assertThat(router.route(Topics.of(setup.deviceId(), Channel.EVENTS), node.toString())).isTrue();
    }

    private String createBackupCode(Setup setup) throws Exception {
        MvcResult created = mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/slots/1/backup-codes")
                        .header("Authorization", "Bearer " + setup.token()).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated()).andReturn();
        return readField(created, "id");
    }

    private List<Map<String, Object>> unauthorized(Setup setup) {
        return jdbc.queryForList("select occurred_at, detail, slot_number from device_events where key_box_id = ? "
                + "and type = 'UNAUTHORIZED_DOOR_OPEN' order by occurred_at", UUID.fromString(setup.keyBoxId()));
    }

    private Map<String, Object> doorRow(Setup setup, Instant at) {
        return jdbc.queryForMap("select offline_check, matched_event_id from device_events where key_box_id = ? "
                + "and type = 'DOOR_OPENED' and occurred_at = ?", UUID.fromString(setup.keyBoxId()), Timestamp.from(at));
    }

    private UUID reportEventId(Setup setup) {
        return jdbc.queryForObject("select id from device_events where key_box_id = ? and type = 'OFFLINE_CODE_USED'",
                UUID.class, UUID.fromString(setup.keyBoxId()));
    }

    private int notificationCount(Setup setup, String category) {
        return jdbc.queryForObject("select count(*) from owner_notifications where owner_id = ? and category = ?",
                Integer.class, boxOf(setup).getOwnerId(), category);
    }

    private List<String> auditDetails(Setup setup) {
        return jdbc.queryForList("select detail from owner_audit_log where owner_id = ? and action = 'BACKUP_CODE_USED'",
                String.class, boxOf(setup).getOwnerId());
    }
}
