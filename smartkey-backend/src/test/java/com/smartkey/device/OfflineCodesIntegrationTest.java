package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.simulator.SimulatedKeyBox;
import com.smartkey.simulator.SimulatorConfig;
import com.smartkey.simulator.SimulatorTransport;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

//backup codes, the code list sync and the offline use report (H-3a)
class OfflineCodesIntegrationTest extends DeviceTestSupport {

    @Test
    void backupCodeWithoutValidDaysLivesThirtyDays() throws Exception {
        Setup setup = onlineSetup();

        MvcResult created = createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated()).andReturn();

        Instant validFrom = Instant.parse(readField(created, "validFrom"));
        Instant validUntil = Instant.parse(readField(created, "validUntil"));
        assertThat(java.time.Duration.between(validFrom, validUntil)).isEqualTo(java.time.Duration.ofDays(30));
    }

    @Test
    void ownerCreatesABackupCodeThatIsShownOnceAndStoredWithoutThePin() throws Exception {
        Setup setup = onlineSetup();

        MvcResult created = createCode(setup.token(), setup.keyBoxId(), 1, "{\"label\":\"spare\",\"validDays\":30}")
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.slotNumber").value(1))
                .andExpect(jsonPath("$.label").value("spare"))
                .andReturn();
        String pin = readField(created, "code");
        String codeId = readField(created, "id");

        assertThat(pin).matches("\\d{8}");
        Instant validUntil = Instant.parse(readField(created, "validUntil"));
        assertThat(validUntil).isAfter(Instant.now().plus(29, ChronoUnit.DAYS)).isBefore(Instant.now().plus(31, ChronoUnit.DAYS));

        Map<String, Object> row = jdbc.queryForMap("select * from offline_codes where id = ?", UUID.fromString(codeId));
        assertThat(row.values().stream().map(String::valueOf)).noneMatch(value -> value.contains(pin));
        assertThat((String) row.get("pbkdf2_hash")).isNotBlank();
        assertThat((String) row.get("code_hmac")).hasSize(64);
        assertThat(row.get("kind")).isEqualTo("BACKUP");
        assertThat(((Number) row.get("pbkdf2_iterations")).intValue()).isEqualTo(120000);

        String listing = listCodes(setup.token(), setup.keyBoxId()).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(codeId))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].needsReview").value(false))
                .andReturn().getResponse().getContentAsString();
        assertThat(listing).doesNotContain(pin).doesNotContain("pbkdf2").doesNotContain("salt").doesNotContain("hash")
                .doesNotContain("\"code\"");
        assertThat(auditDetails(setup, "BACKUP_CODE_CREATED")).hasSize(1).allSatisfy(detail ->
                assertThat(detail).doesNotContain(pin).contains("slot=1"));
    }

    @Test
    void anotherOwnerGetsNotFoundOnEveryEndpointAndNothingChanges() throws Exception {
        Setup setup = onlineSetup();
        String codeId = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        Setup other = onlineSetup();
        String stranger = other.token();
        int commandsBefore = commandsOf(setup).size();

        createCode(stranger, setup.keyBoxId(), 1, "{}").andExpect(status().isNotFound());
        listCodes(stranger, setup.keyBoxId()).andExpect(status().isNotFound());
        mvc.perform(delete("/api/key-boxes/" + setup.keyBoxId() + "/backup-codes/" + codeId)
                .header("Authorization", "Bearer " + stranger)).andExpect(status().isNotFound());
        mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/backup-codes/" + codeId + "/review")
                .header("Authorization", "Bearer " + stranger)).andExpect(status().isNotFound());
        syncNow(stranger, setup.keyBoxId()).andExpect(status().isNotFound());
        //the own box with the code id of another box is not found either
        mvc.perform(delete("/api/key-boxes/" + other.keyBoxId() + "/backup-codes/" + codeId)
                .header("Authorization", "Bearer " + stranger)).andExpect(status().isNotFound());

        assertThat(commandsOf(setup)).hasSize(commandsBefore);
        assertThat(codeRow(codeId).get("revoked_at")).isNull();
        assertThat(auditDetails(setup, "BACKUP_CODE_REVOKED")).isEmpty();
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(1);
    }

    @Test
    void endpointsNeedALoginAndValidateTheirInput() throws Exception {
        Setup setup = onlineSetup();
        mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/slots/1/backup-codes")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        createCode(setup.token(), setup.keyBoxId(), 1, "{\"validDays\":0}").andExpect(status().isBadRequest());
        createCode(setup.token(), setup.keyBoxId(), 1, "{\"validDays\":366}").andExpect(status().isBadRequest());
        createCode(setup.token(), setup.keyBoxId(), 1, "{\"label\":\"" + "x".repeat(61) + "\"}")
                .andExpect(status().isBadRequest());
        createCode(setup.token(), setup.keyBoxId(), 9, "{}").andExpect(status().isNotFound());
        assertThat(codeCount(setup)).isZero();
    }

    @Test
    void aSlotHoldsAtMostThreeLiveBackupCodes() throws Exception {
        Setup setup = onlineSetup();
        for (int i = 0; i < 3; i++) {
            createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated());
        }

        createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isConflict());

        assertThat(codeCount(setup)).isEqualTo(3);
        //a revoked code frees its place
        String firstId = objectMapper.readTree(listCodes(setup.token(), setup.keyBoxId()).andReturn().getResponse()
                .getContentAsString()).get(0).get("id").asText();
        mvc.perform(delete("/api/key-boxes/" + setup.keyBoxId() + "/backup-codes/" + firstId)
                .header("Authorization", "Bearer " + setup.token())).andExpect(status().isNoContent());
        createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated());
    }

    @Test
    void creatingACodeOnAnOnlineBoxQueuesASyncWithVerificationDataOnly() throws Exception {
        Setup setup = onlineSetup();

        MvcResult created = createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn();
        String pin = readField(created, "code");

        DeviceCommand sync = latestSync(setup);
        assertThat(sync.getSyncVersion()).isEqualTo(1);
        assertThat(sync.getStatus()).isIn(CommandStatus.PENDING, CommandStatus.SENT);
        assertThat(sync.getPayload()).doesNotContain(pin);
        JsonNode payload = objectMapper.readTree(sync.getPayload());
        assertThat(payload.get("type").asText()).isEqualTo("SYNC_CODES");
        assertThat(payload.get("version").asLong()).isEqualTo(1);
        assertThat(payload.get("codes")).hasSize(1);
        JsonNode entry = payload.get("codes").get(0);
        Map<String, Object> row = codeRow(readField(created, "id"));
        assertThat(entry.get("codeRef").asText()).isEqualTo(readField(created, "id"));
        assertThat(entry.get("kind").asText()).isEqualTo("BACKUP");
        assertThat(entry.get("algorithm").asText()).isEqualTo("PBKDF2-HMAC-SHA256");
        assertThat(entry.get("salt").asText()).isEqualTo(row.get("pbkdf2_salt"));
        assertThat(entry.get("hash").asText()).isEqualTo(row.get("pbkdf2_hash"));
        assertThat(entry.get("iterations").asInt()).isEqualTo(120000);
        assertThat(entry.has("code")).isFalse();
        assertThat(Instant.parse(payload.get("expiresAt").asText())).isAfter(Instant.now());
    }

    @Test
    void anOfflineBoxGetsItsCodesWhenItComesBack() throws Exception {
        Setup setup = setupAroundNow();
        createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated());

        assertThat(syncsOf(setup)).isEmpty();
        assertThat(boxOf(setup).hasUnsyncedCodes()).isTrue();

        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\"}");

        assertThat(syncsOf(setup)).hasSize(1);
        //a second heartbeat does not queue another sync of the same version
        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\"}");
        assertThat(syncsOf(setup)).hasSize(1);
    }

    @Test
    void aNewerChangeReplacesASyncThatIsStillInFlight() throws Exception {
        Setup setup = onlineSetup();
        createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated());
        DeviceCommand first = latestSync(setup);

        createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated());

        DeviceCommand replaced = reload(first);
        assertThat(replaced.getStatus()).isEqualTo(CommandStatus.EXPIRED);
        assertThat(replaced.getPayload()).contains("\"redacted\":true").doesNotContain("salt").doesNotContain("hash");
        DeviceCommand second = latestSync(setup);
        assertThat(second.getSyncVersion()).isEqualTo(2);
        assertThat(objectMapper.readTree(second.getPayload()).get("codes")).hasSize(2);
        assertThat(syncsOf(setup).stream().filter(c -> !c.isTerminal())).hasSize(1);
    }

    @Test
    void anAcknowledgedSyncMovesTheSyncedVersionAndRedactsThePayload() throws Exception {
        Setup setup = onlineSetup();
        createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated());
        listCodes(setup.token(), setup.keyBoxId()).andExpect(jsonPath("$[0].synced").value(false));
        DeviceCommand sync = latestSync(setup);

        sendAck(setup, sync.getId(), "OK");

        DeviceCommand acked = reload(sync);
        assertThat(acked.getStatus()).isEqualTo(CommandStatus.ACKED);
        assertThat(acked.getPayload()).contains("\"redacted\":true").doesNotContain("salt").doesNotContain("hash");
        assertThat(boxOf(setup).getSyncedCodesVersion()).isEqualTo(1);
        assertThat(boxOf(setup).getCodesSyncedAt()).isNotNull();
        listCodes(setup.token(), setup.keyBoxId()).andExpect(jsonPath("$[0].synced").value(true));
        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\"}");
        assertThat(syncsOf(setup)).hasSize(1);
    }

    @Test
    void aRejectedSyncKeepsTheBoxDirtyAndIsTriedAgainOnTheNextHeartbeat() throws Exception {
        Setup setup = onlineSetup();
        createCode(setup.token(), setup.keyBoxId(), 1, "{}").andExpect(status().isCreated());
        DeviceCommand sync = latestSync(setup);

        sendAck(setup, sync.getId(), "REJECTED");

        assertThat(reload(sync).getStatus()).isEqualTo(CommandStatus.REJECTED);
        assertThat(reload(sync).getPayload()).contains("\"redacted\":true");
        assertThat(boxOf(setup).getSyncedCodesVersion()).isZero();
        sendStatus(setup, "{\"online\":true,\"mode\":\"ONLINE\"}");
        assertThat(syncsOf(setup)).hasSize(2);
        assertThat(latestSync(setup).getId()).isNotEqualTo(sync.getId());
    }

    @Test
    void revokingACodeChangesTheListAndRepeatingItChangesNothing() throws Exception {
        Setup setup = onlineSetup();
        String codeId = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        sendAck(setup, latestSync(setup).getId(), "OK");

        revoke(setup, codeId).andExpect(status().isNoContent());

        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);
        assertThat(codeRow(codeId).get("revoked_at")).isNotNull();
        DeviceCommand sync = latestSync(setup);
        assertThat(sync.getSyncVersion()).isEqualTo(2);
        assertThat(objectMapper.readTree(sync.getPayload()).get("codes")).isEmpty();
        listCodes(setup.token(), setup.keyBoxId()).andExpect(jsonPath("$[0].status").value("REVOKED"));

        revoke(setup, codeId).andExpect(status().isNoContent());
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);
        assertThat(auditDetails(setup, "BACKUP_CODE_REVOKED")).hasSize(1);
    }

    @Test
    void manualSyncIsQueuedAuditedAndReusedWhileInFlight() throws Exception {
        Setup setup = onlineSetup();

        syncNow(setup.token(), setup.keyBoxId()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.type").value("SYNC_CODES"));
        syncNow(setup.token(), setup.keyBoxId()).andExpect(status().isAccepted());

        assertThat(syncsOf(setup)).hasSize(1);
        assertThat(auditDetails(setup, "CODES_SYNC_REQUESTED")).hasSize(2);
        assertThat(objectMapper.readTree(latestSync(setup).getPayload()).get("codes")).isEmpty();
    }

    @Test
    void manualSyncIsRefusedForAnOfflineBox() throws Exception {
        Setup setup = setupAroundNow();

        syncNow(setup.token(), setup.keyBoxId()).andExpect(status().isConflict());

        assertThat(syncsOf(setup)).isEmpty();
    }

    @Test
    void offlineUseIsIngestedOnceAndTheCodeLeavesTheList() throws Exception {
        Setup setup = onlineSetup();
        String codeId = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        sendAck(setup, latestSync(setup).getId(), "OK");
        UUID messageId = UUID.randomUUID();

        sendOfflineUse(setup, messageId, codeId, 1, "GRANTED", Instant.now());

        Map<String, Object> row = codeRow(codeId);
        assertThat(row.get("used_at")).isNotNull();
        assertThat(row.get("needs_review")).isEqualTo(true);
        assertThat(eventTypesOf(setup)).contains(EventType.OFFLINE_CODE_USED, EventType.BACKUP_CODE_USED);
        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and type = 'OFFLINE_CODE_USED' "
                + "and detail is null and slot_number = 1", Integer.class, UUID.fromString(setup.keyBoxId()))).isEqualTo(1);
        List<Map<String, Object>> attempts = jdbc.queryForList(
                "select source, outcome, phase, cabin_id from access_attempts where offline_code_id = ?", UUID.fromString(codeId));
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).get("source")).isEqualTo("OFFLINE");
        assertThat(attempts.get(0).get("outcome")).isEqualTo("GRANTED");
        assertThat(attempts.get(0).get("cabin_id").toString()).isEqualTo(setup.cabinId());
        assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(1);
        assertThat(auditDetails(setup, "BACKUP_CODE_USED")).hasSize(1).allSatisfy(detail ->
                assertThat(detail).contains("inWindow=true").contains("afterRevocation=false"));
        //the version moved, the box gets a new list without the used code
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);
        DeviceCommand sync = latestSync(setup);
        assertThat(sync.getSyncVersion()).isEqualTo(2);
        assertThat(objectMapper.readTree(sync.getPayload()).get("codes")).isEmpty();
        listCodes(setup.token(), setup.keyBoxId()).andExpect(jsonPath("$[0].status").value("USED"))
                .andExpect(jsonPath("$[0].needsReview").value(true));
    }

    @Test
    void repeatedReportsOfTheSameUseChangeNothing() throws Exception {
        Setup setup = onlineSetup();
        String codeId = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        UUID messageId = UUID.randomUUID();
        sendOfflineUse(setup, messageId, codeId, 1, "GRANTED", Instant.now());
        int commands = commandsOf(setup).size();

        //same message id: broker redelivery
        sendOfflineUse(setup, messageId, codeId, 1, "GRANTED", Instant.now());
        //new message id: the box sent the report again after a restart
        sendOfflineUse(setup, UUID.randomUUID(), codeId, 1, "GRANTED", Instant.now());

        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isEqualTo(1);
        assertThat(countEvents(setup, EventType.BACKUP_CODE_USED)).isEqualTo(1);
        assertThat(countEvents(setup, EventType.DEVICE_MESSAGE_REJECTED)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from access_attempts where offline_code_id = ?", Integer.class,
                UUID.fromString(codeId))).isEqualTo(1);
        assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(1);
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);
        assertThat(commandsOf(setup)).hasSize(commands);
    }

    @Test
    void reportsWithoutAValidCodeOfThisBoxAreRefusedAndChangeNothing() throws Exception {
        Setup setup = onlineSetup();
        Setup other = onlineSetup();
        String ownCode = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        String foreignCode = readField(createCode(other.token(), other.keyBoxId(), 1, "{}").andReturn(), "id");
        long version = boxOf(setup).getCodesVersion();

        sendOfflineUse(setup, UUID.randomUUID(), UUID.randomUUID().toString(), 1, "GRANTED", Instant.now());
        sendOfflineUse(setup, UUID.randomUUID(), foreignCode, 1, "GRANTED", Instant.now());
        sendOfflineUse(setup, UUID.randomUUID(), null, 1, "GRANTED", Instant.now());
        sendOfflineUse(setup, UUID.randomUUID(), ownCode, 1, "REJECTED", Instant.now());
        sendOfflineUse(setup, UUID.randomUUID(), ownCode, 2, "GRANTED", Instant.now());

        assertThat(countEvents(setup, EventType.DEVICE_MESSAGE_REJECTED)).isEqualTo(5);
        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isZero();
        assertThat(codeRow(ownCode).get("used_at")).isNull();
        assertThat(codeRow(foreignCode).get("used_at")).isNull();
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(version);
        assertThat(jdbc.queryForObject("select count(*) from access_attempts where source = 'OFFLINE' and offline_code_id in (?, ?)",
                Integer.class, UUID.fromString(ownCode), UUID.fromString(foreignCode))).isZero();
    }

    @Test
    void useAfterRevocationAndOutsideTheWindowIsKeptAndFlaggedForReview() throws Exception {
        Setup setup = onlineSetup();
        String revokedCode = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        String lateCode = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{\"validDays\":1}").andReturn(), "id");
        revoke(setup, revokedCode).andExpect(status().isNoContent());

        sendOfflineUse(setup, UUID.randomUUID(), revokedCode, 1, "GRANTED", Instant.now());
        sendOfflineUse(setup, UUID.randomUUID(), lateCode, 1, "GRANTED", Instant.now().plus(10, ChronoUnit.DAYS));

        assertThat(codeRow(revokedCode).get("used_at")).isNotNull();
        assertThat(codeRow(lateCode).get("needs_review")).isEqualTo(true);
        assertThat(auditDetails(setup, "BACKUP_CODE_USED")).anySatisfy(detail ->
                assertThat(detail).contains("afterRevocation=true"));
        assertThat(auditDetails(setup, "BACKUP_CODE_USED")).anySatisfy(detail ->
                assertThat(detail).contains("inWindow=false"));
        assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(2);
    }

    @Test
    void ownerReviewsAUsedCodeOnceAndCannotReviewOrRevokeTheWrongOne() throws Exception {
        Setup setup = onlineSetup();
        String unused = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        String used = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");
        sendOfflineUse(setup, UUID.randomUUID(), used, 1, "GRANTED", Instant.now());

        review(setup, unused).andExpect(status().isConflict());
        revoke(setup, used).andExpect(status().isConflict());
        review(setup, used).andExpect(status().isNoContent());
        review(setup, used).andExpect(status().isNoContent());

        assertThat(codeRow(used).get("needs_review")).isEqualTo(false);
        assertThat(codeRow(used).get("reviewed_at")).isNotNull();
        assertThat(auditDetails(setup, "BACKUP_CODE_REVIEWED")).hasSize(1);
        listCodes(setup.token(), setup.keyBoxId()).andExpect(status().isOk());
    }

    @Test
    void offlineAttemptsNeverFeedTheOnlineLockoutCounter() throws Exception {
        Setup setup = onlineSetup();
        String codeId = readField(createCode(setup.token(), setup.keyBoxId(), 1, "{}").andReturn(), "id");

        sendOfflineUse(setup, UUID.randomUUID(), codeId, 1, "GRANTED", Instant.now());

        assertThat(jdbc.queryForObject("select count(*) from access_attempts where cabin_id = ? and outcome <> 'GRANTED'",
                Integer.class, UUID.fromString(setup.cabinId()))).isZero();
    }

    @Test
    void noPinHashOrSaltReachesTheLogsTheAuditOrTheEventHistory() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        try {
            Setup setup = onlineSetup();
            MvcResult created = createCode(setup.token(), setup.keyBoxId(), 1, "{\"label\":\"door\"}").andReturn();
            String pin = readField(created, "code");
            String codeId = readField(created, "id");
            Map<String, Object> row = codeRow(codeId);
            DeviceCommand sync = latestSync(setup);
            sendAck(setup, sync.getId(), "OK");
            sendOfflineUse(setup, UUID.randomUUID(), codeId, 1, "GRANTED", Instant.now());
            sendOfflineUse(setup, UUID.randomUUID(), UUID.randomUUID().toString(), 1, "GRANTED", Instant.now());
            review(setup, codeId);

            List<String> secrets = List.of(pin, (String) row.get("pbkdf2_hash"), (String) row.get("pbkdf2_salt"),
                    (String) row.get("code_hmac"));
            String logs = String.join("\n", appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
            String audit = String.join("\n", jdbc.queryForList("select detail from owner_audit_log where owner_id = ?",
                    String.class, boxOf(setup).getOwnerId()));
            String history = String.join("\n", jdbc.queryForList(
                    "select coalesce(detail, '') from device_events where key_box_id = ?", String.class,
                    UUID.fromString(setup.keyBoxId())));
            String notifications = String.join("\n", jdbc.queryForList(
                    "select title || ' ' || body from owner_notifications where owner_id = ?", String.class,
                    boxOf(setup).getOwnerId()));
            String commands = String.join("\n", commandsOf(setup).stream().map(DeviceCommand::getPayload).toList());
            String responses = listCodes(setup.token(), setup.keyBoxId()).andReturn().getResponse().getContentAsString();

            for (String secret : secrets) {
                assertThat(logs).doesNotContain(secret);
                assertThat(audit).doesNotContain(secret);
                assertThat(history).doesNotContain(secret);
                assertThat(notifications).doesNotContain(secret);
                assertThat(commands).doesNotContain(secret);
                assertThat(responses).doesNotContain(secret);
            }
        } finally {
            root.detachAppender(appender);
        }
    }

    @Test
    void simulatedBoxPreloadsCodesUsesThemOfflineAndReconnectsWithoutDuplicates() throws Exception {
        Setup setup = setupAroundNow();
        LoopbackTransport transport = new LoopbackTransport(setup.deviceId());
        doAnswer(invocation -> {
            transport.deliverCommand(invocation.getArgument(1));
            return null;
        }).when(publisher).publish(eq(Topics.commands(setup.deviceId())), anyString());
        SimulatedKeyBox box = new SimulatedKeyBox(new SimulatorConfig("tcp://localhost:1883", setup.deviceId(), 2,
                null, null, null, null), transport);
        box.connect();
        assertThat(boxOf(setup).isOnline()).isTrue();

        //the owner creates a code while the box is online, the box stores the verification data
        MvcResult created = createCode(setup.token(), setup.keyBoxId(), 1, "{\"label\":\"guest door\"}").andReturn();
        String pin = readField(created, "code");
        String codeId = readField(created, "id");
        eventually(() -> {
            assertThat(box.describe()).contains("codes=1").contains("codesVersion=1");
            assertThat(boxOf(setup).getSyncedCodesVersion()).isEqualTo(1);
        });

        //the link drops, the box checks the code on its own and keeps the report
        box.crash();
        sendStatus(setup, "{\"online\":false}");
        assertThat(box.offlineScan(1, "00000000".equals(pin) ? "11111111" : "00000000")).isFalse();
        assertThat(box.offlineScan(1, pin)).isTrue();
        assertThat(box.offlineScan(1, pin)).isFalse();
        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isZero();

        //the box comes back: the report is ingested and the new list replaces the old one
        box.connect();

        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isEqualTo(1);
        assertThat(codeRow(codeId).get("used_at")).isNotNull();
        eventually(() -> {
            assertThat(box.describe()).contains("codes=0").contains("codesVersion=2");
            assertThat(boxOf(setup).getSyncedCodesVersion()).isEqualTo(2);
        });
        assertThat(notificationCount(setup, "DEVICE_BACKUP_CODE_USED")).isEqualTo(1);

        //replays of the same report, with the same and with a new message id, change nothing
        String report = transport.reports.get(0);
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), report);
        ObjectNode again = (ObjectNode) objectMapper.readTree(report);
        again.put("messageId", UUID.randomUUID().toString());
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), again.toString());
        assertThat(countEvents(setup, EventType.OFFLINE_CODE_USED)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from access_attempts where offline_code_id = ?", Integer.class,
                UUID.fromString(codeId))).isEqualTo(1);
        assertThat(boxOf(setup).getCodesVersion()).isEqualTo(2);
        assertThat(box.offlineScan(1, pin)).isFalse();
        box.stop();
        transport.close();
    }

    //helpers

    //commands reach the box on another thread like they do from the broker, so the checks wait for the result
    private void eventually(Runnable assertion) throws InterruptedException {
        long deadline = System.nanoTime() + java.time.Duration.ofSeconds(15).toNanos();
        while (true) {
            try {
                assertion.run();
                return;
            } catch (AssertionError ex) {
                if (System.nanoTime() > deadline) {
                    throw ex;
                }
                Thread.sleep(100);
            }
        }
    }

    private Setup onlineSetup() throws Exception {
        Setup setup = setupAroundNow();
        sendStatus(setup, "{\"online\":true,\"firmware\":\"1.0.0\",\"mode\":\"ONLINE\"}");
        assertThat(boxOf(setup).isOnline()).isTrue();
        return setup;
    }

    private ResultActions createCode(String token, String boxId, int slot, String body) throws Exception {
        return mvc.perform(post("/api/key-boxes/" + boxId + "/slots/" + slot + "/backup-codes")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions listCodes(String token, String boxId) throws Exception {
        return mvc.perform(get("/api/key-boxes/" + boxId + "/backup-codes").header("Authorization", "Bearer " + token));
    }

    private ResultActions revoke(Setup setup, String codeId) throws Exception {
        return mvc.perform(delete("/api/key-boxes/" + setup.keyBoxId() + "/backup-codes/" + codeId)
                .header("Authorization", "Bearer " + setup.token()));
    }

    private ResultActions review(Setup setup, String codeId) throws Exception {
        return mvc.perform(post("/api/key-boxes/" + setup.keyBoxId() + "/backup-codes/" + codeId + "/review")
                .header("Authorization", "Bearer " + setup.token()));
    }

    private ResultActions syncNow(String token, String boxId) throws Exception {
        return mvc.perform(post("/api/key-boxes/" + boxId + "/sync-codes").header("Authorization", "Bearer " + token));
    }

    private void sendOfflineUse(Setup setup, UUID messageId, String codeRef, int slot, String outcome, Instant occurredAt) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", messageId.toString());
        node.put("type", EventType.OFFLINE_CODE_USED.name());
        node.put("slot", slot);
        node.put("occurredAt", occurredAt.toString());
        if (codeRef != null) {
            node.put("codeRef", codeRef);
        }
        node.put("outcome", outcome);
        node.put("syncVersion", 1);
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), node.toString());
    }

    private List<DeviceCommand> syncsOf(Setup setup) {
        return commandsOf(setup).stream().filter(command -> command.getType() == CommandType.SYNC_CODES).toList();
    }

    private DeviceCommand latestSync(Setup setup) {
        List<DeviceCommand> syncs = syncsOf(setup);
        assertThat(syncs).isNotEmpty();
        return syncs.get(0);
    }

    private Map<String, Object> codeRow(String codeId) {
        return jdbc.queryForMap("select * from offline_codes where id = ?", UUID.fromString(codeId));
    }

    private int codeCount(Setup setup) {
        return jdbc.queryForObject("select count(*) from offline_codes where key_box_id = ?", Integer.class,
                UUID.fromString(setup.keyBoxId()));
    }

    private int countEvents(Setup setup, EventType type) {
        return jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and type = ?",
                Integer.class, UUID.fromString(setup.keyBoxId()), type.name());
    }

    private int notificationCount(Setup setup, String category) {
        return jdbc.queryForObject("select count(*) from owner_notifications where owner_id = ? and category = ?",
                Integer.class, boxOf(setup).getOwnerId(), category);
    }

    private List<String> auditDetails(Setup setup, String action) {
        return jdbc.queryForList("select detail from owner_audit_log where owner_id = ? and action = ?",
                String.class, boxOf(setup).getOwnerId(), action);
    }

    //the broker is replaced by direct calls: the box publishes into the router, commands come back through the mock
    private class LoopbackTransport implements SimulatorTransport {

        private final String deviceId;
        private final List<String> reports = new ArrayList<>();
        private final ExecutorService delivery = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "loopback-delivery");
            thread.setDaemon(true);
            return thread;
        });
        private Consumer<String> handler;
        private volatile boolean connected;

        LoopbackTransport(String deviceId) {
            this.deviceId = deviceId;
        }

        //the dispatcher calls this after a commit, the ack must not run in that thread
        void deliverCommand(String payload) {
            if (connected && handler != null) {
                delivery.submit(() -> handler.accept(payload));
            }
        }

        void close() {
            delivery.shutdownNow();
        }

        @Override
        public void connect() {
            connected = true;
        }

        @Override
        public void crash() {
            connected = false;
        }

        @Override
        public void publish(String topic, String payload, boolean retained) {
            if (!connected) {
                return;
            }
            if (topic.endsWith("/events") && payload.contains("OFFLINE_CODE_USED")) {
                reports.add(payload);
            }
            router.route(topic, payload);
        }

        @Override
        public void onCommand(Consumer<String> handler) {
            this.handler = handler;
        }

        @Override
        public boolean isConnected() {
            return connected;
        }
    }
}
