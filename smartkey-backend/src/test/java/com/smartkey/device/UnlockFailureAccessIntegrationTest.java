package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.service.CommandDispatcher;
import com.smartkey.device.service.PublishFailedException;

//same properties as DeviceReliabilityIntegrationTest, so both share one spring context
@TestPropertySource(properties = {
        "smartkey.device.ack-timeout=1ms",
        "smartkey.device.max-attempts=2"
})
class UnlockFailureAccessIntegrationTest extends DeviceTestSupport {

    @Autowired
    private CommandDispatcher dispatcher;

    @Test
    void acknowledgedUnlockKeepsTheCodeSingleUse() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand unlock = latestCommand(setup);

        sendAck(setup, unlock.getId(), "OK");

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.ACKED);
        assertThat(departureConsumed(setup)).isTrue();
        scan(setup, pin);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
    }

    @Test
    void definitiveRejectionGivesTheCodeBackForOneMoreUse() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand first = latestCommand(setup);

        sendAck(setup, first.getId(), "REJECTED");

        assertThat(reload(first).getStatus()).isEqualTo(CommandStatus.REJECTED);
        assertThat(departureConsumed(setup)).isFalse();
        scan(setup, pin);
        DeviceCommand second = latestCommand(setup);
        assertThat(second.getType()).isEqualTo(CommandType.UNLOCK);
        assertThat(second.getId()).isNotEqualTo(first.getId());
        sendAck(setup, second.getId(), "OK");
        scan(setup, pin);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
    }

    @Test
    void repeatedRejectionOfAnOldCommandCannotRestoreANewerUse() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand first = latestCommand(setup);
        sendAck(setup, first.getId(), "REJECTED");
        scan(setup, pin);
        DeviceCommand second = latestCommand(setup);
        sendAck(setup, second.getId(), "OK");

        //duplicate delivery of the first answer after the guest got in with the second unlock
        sendAck(setup, first.getId(), "REJECTED");
        sendAck(setup, second.getId(), "REJECTED");

        assertThat(reload(second).getStatus()).isEqualTo(CommandStatus.ACKED);
        assertThat(departureConsumed(setup)).isTrue();
        scan(setup, pin);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
    }

    @Test
    void unlockThatExpiresAfterBeingSentKeepsTheCodeUsedAndAlertsTheOwner() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand unlock = latestCommand(setup);
        assertThat(unlock.getStatus()).isEqualTo(CommandStatus.SENT);
        expireNow(unlock);

        requeueLateCommands();

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.EXPIRED);
        assertThat(departureConsumed(setup)).isTrue();
        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.UNLOCK_UNCONFIRMED);
        String body = jdbc.queryForObject("select n.body from owner_notifications n join key_boxes b on b.owner_id = n.owner_id "
                + "where b.id = ? and n.category = 'DEVICE_UNLOCK_UNCONFIRMED'", String.class, UUID.fromString(setup.keyBoxId()));
        assertThat(body).contains("nu se reactivează automat", "emite coduri noi").doesNotContain(pin);
        scan(setup, pin);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
    }

    @Test
    void lostAcknowledgementIsRetriedThenFailsWithoutReusingTheCode() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand unlock = latestCommand(setup);

        requeueLateCommands();
        dispatcher.dispatchPending();
        assertThat(reload(unlock).getAttempts()).isEqualTo(2);
        requeueLateCommands();

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.FAILED);
        assertThat(eventTypesOf(setup)).contains(EventType.COMMAND_FAILED);
        assertThat(departureConsumed(setup)).isTrue();

        //the ok that was lost arrives at last: the command stays failed and the code stays used
        sendAck(setup, unlock.getId(), "OK");
        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.FAILED);
        scan(setup, pin);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
        String body = jdbc.queryForObject("select n.body from owner_notifications n join key_boxes b on b.owner_id = n.owner_id "
                + "where b.id = ? and n.category = 'DEVICE_COMMAND_FAILED'", String.class, UUID.fromString(setup.keyBoxId()));
        assertThat(body).contains("nu se reactivează automat", "emite coduri noi").doesNotContain(pin);
    }

    @Test
    void uncertainPublishResultNeverGivesTheCodeBack() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        //the broker call fails after it started: the command may or may not have reached the box
        doThrow(new PublishFailedException("mqtt publish failed: timeout"))
                .when(publisher).publish(anyString(), anyString());
        scan(setup, pin);
        DeviceCommand unlock = latestCommand(setup);
        assertThat(reload(unlock).getAttempts()).isEqualTo(1);
        assertThat(reload(unlock).getLastPublishError()).isEqualTo("PUBLISH_FAILED_OR_UNCERTAIN");
        expireNow(unlock);

        requeueLateCommands();

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.EXPIRED);
        assertThat(departureConsumed(setup)).isTrue();
        assertThat(eventTypesOf(setup)).contains(EventType.UNLOCK_UNCONFIRMED);
        reset(publisher);
        scan(setup, pin);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.DENY);
    }

    @Test
    void unlockThatExpiredBeforeAnyPublishGivesTheCodeBack() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand unlock = latestCommand(setup);
        //state of a command that waited in the outbox until its ttl, for example while the dispatcher was down
        jdbc.update("update device_commands set status = 'PENDING', attempts = 0, sent_at = null, "
                + "last_publish_attempt_at = null, expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(1)), unlock.getId());

        dispatcher.dispatchPending();

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.EXPIRED);
        assertThat(departureConsumed(setup)).isFalse();
        assertThat(eventTypesOf(setup)).doesNotContain(EventType.UNLOCK_UNCONFIRMED);
        scan(setup, pin);
        assertThat(latestCommand(setup).getType()).isEqualTo(CommandType.UNLOCK);
    }

    @Test
    void lateRejectionAfterExpiryStillProvesTheDoorStayedLocked() throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand unlock = latestCommand(setup);
        expireNow(unlock);

        sendAck(setup, unlock.getId(), "REJECTED");

        assertThat(reload(unlock).getStatus()).isEqualTo(CommandStatus.EXPIRED);
        assertThat(departureConsumed(setup)).isFalse();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void pinNeverAppearsInLogsEventsNotificationsOrAudit(CapturedOutput output) throws Exception {
        Setup setup = setupAroundNow();
        String pin = checkedInDeparturePin(setup);
        scan(setup, pin);
        DeviceCommand rejected = latestCommand(setup);
        sendAck(setup, rejected.getId(), "REJECTED");
        scan(setup, pin);
        DeviceCommand unanswered = latestCommand(setup);
        expireNow(unanswered);
        requeueLateCommands();

        assertThat(output.getAll()).doesNotContain(pin);
        UUID boxId = UUID.fromString(setup.keyBoxId());
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and detail like ?",
                Integer.class, boxId, "%" + pin + "%")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from device_commands where key_box_id = ? and payload like ?",
                Integer.class, boxId, "%" + pin + "%")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from owner_notifications n join key_boxes b on b.owner_id = n.owner_id "
                + "where b.id = ? and (n.title like ? or n.body like ?)", Integer.class, boxId, "%" + pin + "%", "%" + pin + "%"))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log l join key_boxes b on b.owner_id = l.owner_id "
                + "where b.id = ? and l.detail like ?", Integer.class, boxId, "%" + pin + "%")).isZero();
    }

    //the departure pin is used up when the compartment opens, so the failure rules are checked with it
    //the arrival pin is used up only by the check-in, see ArrivalPinCheckInIntegrationTest
    private String checkedInDeparturePin(Setup setup) throws Exception {
        String pin = issueDepartureCode(setup);
        assertThat(reservationService.markCheckedIn(UUID.fromString(setup.cabinId()), Instant.now())).isTrue();
        return pin;
    }

    private boolean departureConsumed(Setup setup) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select departure_consumed_at is not null from access_codes "
                + "where reservation_id = ? and revoked_at is null", Boolean.class, UUID.fromString(setup.reservationId())));
    }

    private void expireNow(DeviceCommand command) {
        jdbc.update("update device_commands set expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(1)), command.getId());
    }

    //waits past the 1ms ack timeout of this context
    private void requeueLateCommands() throws InterruptedException {
        Thread.sleep(5);
        dispatcher.requeueUnacked();
    }
}
