package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.reservation.domain.ReservationStatus;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

//CT12, the staff rfid card from the tap on the box to the unlock command, the audit and the alerts (CF28)
class RfidScanIntegrationTest extends DeviceTestSupport {

    @Test
    void anAcceptedCardUnlocksTheSlotWithoutPhaseAndWithoutConsumingAGuestCode() throws Exception {
        Setup setup = setupAroundNow();
        String guestCode = issueCode(setup);
        String uid = uniqueUid();
        String cardId = registerCard(setup, "Maria", uid, setup.cabinId());

        tap(setup, uid);

        DeviceCommand unlock = latestCommand(setup);
        assertThat(unlock.getType()).isEqualTo(CommandType.UNLOCK);
        assertThat(unlock.getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(unlock.getPayload()).contains("\"source\":\"STAFF\"").doesNotContain("phase").doesNotContain(uid);
        assertThat(unlock.getAccessCodeId()).isNull();
        assertThat(unlock.getAccessPhase()).isNull();
        verify(publisher).publish(eq(Topics.commands(setup.deviceId())), eq(unlock.getPayload()));
        sendAck(setup, unlock.getId(), "OK");
        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.ACKED);

        assertThat(eventTypesOf(setup)).contains(EventType.STAFF_CARD_USED)
                .doesNotContain(EventType.SCAN_ACCEPTED, EventType.SCAN_REJECTED, EventType.STAFF_CARD_REJECTED);
        List<Map<String, Object>> attempts = jdbc.queryForList(
                "select source, outcome, phase, cabin_id from access_attempts where staff_card_id = ?", UUID.fromString(cardId));
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).get("source")).isEqualTo("RFID");
        assertThat(attempts.get(0).get("outcome")).isEqualTo("GRANTED");
        assertThat(attempts.get(0).get("phase")).isNull();
        assertThat(attempts.get(0).get("cabin_id").toString()).isEqualTo(setup.cabinId());
        assertThat(jdbc.queryForObject("select last_used_at from staff_rfid_cards where id = ?", java.sql.Timestamp.class,
                UUID.fromString(cardId))).isNotNull();
        assertThat(auditDetails(setup, "STAFF_CARD_USED")).hasSize(1).allSatisfy(detail ->
                assertThat(detail).contains("slot=1").doesNotContain(uid));
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where owner_id = ? and action = 'STAFF_CARD_USED' "
                + "and entity_id = ?", Integer.class, boxOf(setup).getOwnerId(), UUID.fromString(cardId))).isEqualTo(1);
        assertThat(notificationCount(setup, "DEVICE_STAFF_CARD_REJECTED")).isZero();

        //the card does not touch the stay and the guest code of the same cabin is still valid
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        scan(setup, guestCode);
        DeviceCommand guestUnlock = latestCommand(setup);
        assertThat(guestUnlock.getId()).isNotEqualTo(unlock.getId());
        assertThat(guestUnlock.getPayload()).contains("\"phase\":\"ARRIVAL\"").doesNotContain("STAFF");
        assertThat(guestUnlock.getAccessCodeId()).isNotNull();
    }

    @Test
    void theDoorOpenedRightAfterACardUnlockIsNotAForcedDoor() throws Exception {
        Setup setup = setupAroundNow();
        String uid = uniqueUid();
        registerCard(setup, "Maria", uid, setup.cabinId());

        tap(setup, uid);
        sendEvent(setup, EventType.DOOR_OPENED, 1);
        sendEvent(setup, EventType.DOOR_CLOSED, 1);

        assertThat(eventTypesOf(setup)).doesNotContain(EventType.UNAUTHORIZED_DOOR_OPEN);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void aCardForAnotherCabinIsDeniedAndTheOwnerIsAlerted() throws Exception {
        Setup setup = setupAroundNow();
        String uid = uniqueUid();
        String otherCabin = createCabin(setup.token());
        String cardId = registerCard(setup, "Other cabin only", uid, otherCabin);

        tap(setup, uid);

        DeviceCommand deny = latestCommand(setup);
        assertThat(deny.getType()).isEqualTo(CommandType.DENY);
        assertThat(deny.getPayload()).contains("\"reason\":\"DENIED\"").doesNotContain(uid);
        assertThat(commandsOf(setup)).noneMatch(command -> command.getType() == CommandType.UNLOCK);
        assertThat(eventTypesOf(setup)).contains(EventType.STAFF_CARD_REJECTED).doesNotContain(EventType.STAFF_CARD_USED);
        assertThat(notificationCount(setup, "DEVICE_STAFF_CARD_REJECTED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from access_attempts where staff_card_id = ?", Integer.class,
                UUID.fromString(cardId))).isZero();
        assertThat(jdbc.queryForObject("select last_used_at from staff_rfid_cards where id = ?", java.sql.Timestamp.class,
                UUID.fromString(cardId))).isNull();
    }

    @Test
    void anUnknownOrMalformedUidIsDeniedLikeAnyOtherRefusal() throws Exception {
        Setup setup = setupAroundNow();
        registerCard(setup, "Maria", uniqueUid(), setup.cabinId());

        tap(setup, uniqueUid());
        tap(setup, "ZZ-NOT-A-UID");

        List<DeviceCommand> commands = commandsOf(setup);
        assertThat(commands).hasSize(2).allSatisfy(command -> {
            assertThat(command.getType()).isEqualTo(CommandType.DENY);
            assertThat(command.getPayload()).doesNotContain("NOT-A-UID");
        });
        assertThat(countEvents(setup, EventType.STAFF_CARD_REJECTED)).isEqualTo(2);
        assertThat(countEvents(setup, EventType.STAFF_CARD_USED)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from access_attempts where cabin_id = ? and source = 'RFID'",
                Integer.class, UUID.fromString(setup.cabinId()))).isZero();
    }

    @Test
    void aRevokedCardIsRefusedAtTheVeryNextTap() throws Exception {
        Setup setup = setupAroundNow();
        String uid = uniqueUid();
        String cardId = registerCard(setup, "Maria", uid, setup.cabinId());
        tap(setup, uid);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.UNLOCK);

        mvc.perform(delete("/api/staff-cards/" + cardId).header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isNoContent());
        tap(setup, uid);

        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
        assertThat(countEvents(setup, EventType.STAFF_CARD_USED)).isEqualTo(1);
        assertThat(countEvents(setup, EventType.STAFF_CARD_REJECTED)).isEqualTo(1);
    }

    @Test
    void refusedCardTapsNeverLockTheGuestsOut() throws Exception {
        Setup setup = setupAroundNow();
        String guestCode = issueCode(setup);

        //more refusals than the guest lockout allows
        for (int i = 0; i < 8; i++) {
            tap(setup, uniqueUid());
        }

        assertThat(jdbc.queryForObject("select count(*) from access_attempts where cabin_id = ? and outcome <> 'GRANTED'",
                Integer.class, UUID.fromString(setup.cabinId()))).isZero();
        scan(setup, guestCode);
        DeviceCommand unlock = latestCommand(setup);
        assertThat(unlock.getType()).isEqualTo(CommandType.UNLOCK);
        assertThat(unlock.getPayload()).contains("\"phase\":\"ARRIVAL\"");
    }

    @Test
    void theSameScanMessageIsHandledOnce() throws Exception {
        Setup setup = setupAroundNow();
        String uid = uniqueUid();
        registerCard(setup, "Maria", uid, setup.cabinId());
        String message = cardScanJson(1, uid);

        router.route(Topics.of(setup.deviceId(), Channel.SCAN), message);
        router.route(Topics.of(setup.deviceId(), Channel.SCAN), message);

        assertThat(commandsOf(setup)).hasSize(1);
        assertThat(countEvents(setup, EventType.STAFF_CARD_USED)).isEqualTo(1);
    }

    @Test
    void aCardScanWithoutAUidIsAnUnreadableMessageAndOpensNothing() throws Exception {
        Setup setup = setupAroundNow();
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", "RFID");
        node.put("slot", 1);
        node.put("scannedAt", Instant.now().toString());

        assertThat(router.route(Topics.of(setup.deviceId(), Channel.SCAN), node.toString())).isFalse();

        assertThat(commandsOf(setup)).isEmpty();
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.STAFF_CARD_USED, EventType.STAFF_CARD_REJECTED);
    }

    @Test
    void aCardTapForAnUnknownSlotIsRefusedLikeACodeScan() throws Exception {
        Setup setup = setupAroundNow();
        String uid = uniqueUid();
        registerCard(setup, "Maria", uid, setup.cabinId());

        router.route(Topics.of(setup.deviceId(), Channel.SCAN), cardScanJson(9, uid));

        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_REJECTED).doesNotContain(EventType.STAFF_CARD_USED);
    }

    @Test
    void theUidNeverReachesTheLogsTheHistoryTheAuditTheNotificationsOrTheCommands() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        try {
            Setup setup = setupAroundNow();
            String accepted = uniqueUid();
            String refused = uniqueUid();
            registerCard(setup, "Maria", accepted, setup.cabinId());

            tap(setup, accepted);
            tap(setup, refused);

            UUID boxId = UUID.fromString(setup.keyBoxId());
            String logs = String.join("\n", appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
            String history = String.join("\n", jdbc.queryForList(
                    "select coalesce(detail, '') from device_events where key_box_id = ?", String.class, boxId));
            String audit = String.join("\n", jdbc.queryForList("select coalesce(detail, '') from owner_audit_log where owner_id = ?",
                    String.class, boxOf(setup).getOwnerId()));
            String notifications = String.join("\n", jdbc.queryForList(
                    "select title || ' ' || body from owner_notifications where owner_id = ?", String.class, boxOf(setup).getOwnerId()));
            String commands = String.join("\n", commandsOf(setup).stream().map(DeviceCommand::getPayload).toList());
            String deadLetters = String.join("\n", jdbc.queryForList("select coalesce(payload, '') from device_dead_letters", String.class));

            for (String uid : List.of(accepted, refused)) {
                assertThat(logs).doesNotContain(uid);
                assertThat(history).doesNotContain(uid);
                assertThat(audit).doesNotContain(uid);
                assertThat(notifications).doesNotContain(uid);
                assertThat(commands).doesNotContain(uid);
                assertThat(deadLetters).doesNotContain(uid);
            }
        } finally {
            root.detachAppender(appender);
        }
    }

    //helpers

    private String uniqueUid() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }

    private String registerCard(Setup setup, String label, String uid, String... cabinIds) throws Exception {
        String cabins = "[" + String.join(",", java.util.Arrays.stream(cabinIds).map(id -> "\"" + id + "\"").toList()) + "]";
        var result = mvc.perform(post("/api/staff-cards").header("Authorization", "Bearer " + setup.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"" + label + "\",\"uid\":\"" + uid + "\",\"cabinIds\":" + cabins + "}"))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "id");
    }

    private String cardScanJson(int slot, String uid) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", "RFID");
        node.put("slot", slot);
        node.put("uid", uid);
        node.put("scannedAt", Instant.now().toString());
        return node.toString();
    }

    private void tap(Setup setup, String uid) {
        router.route(Topics.of(setup.deviceId(), Channel.SCAN), cardScanJson(1, uid));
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
        return jdbc.queryForList("select coalesce(detail, '') from owner_audit_log where owner_id = ? and action = ?",
                String.class, boxOf(setup).getOwnerId(), action);
    }
}
