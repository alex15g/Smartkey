package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.CommandDispatcher;
import com.smartkey.device.service.DeviceCleanupService;
import com.smartkey.device.service.DeviceWatchdog;
import com.smartkey.device.service.PublishFailedException;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationService;

//timers are off in tests, every job is called by hand
//the smallest valid ack timeout makes a sent command late almost at once, two attempts keep the retry test short
@TestPropertySource(properties = {
        "smartkey.device.ack-timeout=1ms",
        "smartkey.device.max-attempts=2"
})
class DeviceReliabilityIntegrationTest extends DeviceTestSupport {

    @Autowired
    private CommandDispatcher dispatcher;

    @Autowired
    private DeviceWatchdog watchdog;

    @Autowired
    private DeviceCleanupService cleanup;

    @Autowired
    private ReservationService reservations;

    @Test
    void commandWithoutAckIsSentAgainThenFails() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        DeviceCommand command = latestCommand(setup);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.SENT);

        requeueLateCommands();
        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.PENDING);

        dispatcher.dispatchPending();
        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(reload(command).getAttempts()).isEqualTo(2);
        //same bytes, so the box can recognise the repeated command id
        verify(publisher, times(2)).publish(eq(Topics.commands(setup.deviceId())), eq(command.getPayload()));

        requeueLateCommands();
        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.FAILED);
        assertThat(eventTypesOf(setup)).contains(EventType.COMMAND_FAILED);
    }

    @Test
    void ackedCommandIsNotSentAgain() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        DeviceCommand command = latestCommand(setup);
        sendAck(setup, command.getId(), "OK");

        requeueLateCommands();

        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.ACKED);
    }

    @Test
    void duplicateAndLateAcksCannotReviveOrChangeACommand() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        DeviceCommand command = latestCommand(setup);
        sendAck(setup, command.getId(), "OK");
        sendAck(setup, command.getId(), "OK");
        sendAck(setup, command.getId(), "REJECTED");
        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.ACKED);

        jdbc.update("update device_commands set status = 'SENT', expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(1)), command.getId());
        sendAck(setup, command.getId(), "OK");
        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.EXPIRED);
    }

    @Test
    void acceptedScanIsPresentInOwnerHistoryWithoutThePin() throws Exception {
        Setup setup = setupAroundNow();
        String pin = issueCode(setup);
        scan(setup, pin);

        assertThat(eventTypesOf(setup)).contains(EventType.SCAN_ACCEPTED);
        assertThat(jdbc.queryForObject("select detail from device_events where key_box_id = ? and type = 'SCAN_ACCEPTED'",
                String.class, UUID.fromString(setup.keyBoxId()))).isNull();
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and detail like ?",
                Integer.class, UUID.fromString(setup.keyBoxId()), "%" + pin + "%")).isZero();
    }

    @Test
    void expiredCommandIsNeverSent() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);
        doThrow(new PublishFailedException("broker down")).when(publisher).publish(anyString(), anyString());
        scan(setup, code);
        DeviceCommand command = latestCommand(setup);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(command.getAttempts()).isEqualTo(1);
        assertThat(command.getLastPublishError()).isEqualTo("PUBLISH_FAILED_OR_UNCERTAIN");

        jdbc.update("update device_commands set expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(5)), command.getId());
        requeueLateCommands();

        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.EXPIRED);
        //only the first failed try reached the publisher
        verify(publisher, times(1)).publish(eq(Topics.commands(setup.deviceId())), anyString());
    }

    @Test
    void publishFailuresEndAsFailedWhenTheAttemptsAreUsed() throws Exception {
        Setup setup = setupAroundNow();
        String code = issueCode(setup);
        doThrow(new PublishFailedException("broker down")).when(publisher).publish(anyString(), anyString());
        scan(setup, code);

        DeviceCommand command = latestCommand(setup);
        assertThat(command.getStatus()).isEqualTo(CommandStatus.SENT);
        assertThat(command.getAttempts()).isEqualTo(1);
        jdbc.update("update device_commands set last_publish_attempt_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(20)), command.getId());
        requeueLateCommands();
        dispatcher.dispatchPending();
        jdbc.update("update device_commands set last_publish_attempt_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(20)), command.getId());
        requeueLateCommands();

        assertThat(reload(command).getStatus()).isEqualTo(CommandStatus.FAILED);
        assertThat(reload(command).getAttempts()).isEqualTo(2);
        assertThat(eventTypesOf(setup)).contains(EventType.COMMAND_FAILED);
    }

    @Test
    void silentBoxIsMarkedOfflineAndAFreshOneIsNot() throws Exception {
        Setup silent = setupAroundNow();
        Setup fresh = setupAroundNow();
        sendStatus(silent, "{\"online\":true}");
        sendStatus(fresh, "{\"online\":true}");
        jdbc.update("update key_boxes set last_seen_at = ? where id = ?",
                Timestamp.from(Instant.now().minus(10, ChronoUnit.MINUTES)), UUID.fromString(silent.keyBoxId()));

        int marked = watchdog.markSilentOffline();

        assertThat(marked).isGreaterThanOrEqualTo(1);
        assertThat(boxOf(silent).isOnline()).isFalse();
        assertThat(eventTypesOf(silent)).contains(EventType.DEVICE_OFFLINE);
        assertThat(boxOf(fresh).isOnline()).isTrue();
    }

    @Test
    void concurrentWatchdogsMarkABoxOfflineOnlyOnce() throws Exception {
        Setup setup = setupAroundNow();
        sendStatus(setup, "{\"online\":true}");
        //boxes left silent by other tests share this database, so they are marked offline before the race starts
        watchdog.markSilentOffline();
        jdbc.update("update key_boxes set last_seen_at = ? where id = ?",
                Timestamp.from(Instant.now().minus(10, ChronoUnit.MINUTES)), UUID.fromString(setup.keyBoxId()));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<Integer> first = pool.submit(() -> {
            ready.countDown();
            go.await();
            return watchdog.markSilentOffline();
        });
        Future<Integer> second = pool.submit(() -> {
            ready.countDown();
            go.await();
            return watchdog.markSilentOffline();
        });
        ready.await();
        go.countDown();

        assertThat(first.get(30, TimeUnit.SECONDS) + second.get(30, TimeUnit.SECONDS)).isEqualTo(1);
        pool.shutdown();
        assertThat(boxOf(setup).isOnline()).isFalse();
        assertThat(eventTypesOf(setup)).containsOnlyOnce(EventType.DEVICE_OFFLINE);
    }

    @Test
    void concurrentDispatchersPublishOneClaimedOutboxCommandOnce() throws Exception {
        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        DeviceCommand command = latestCommand(setup);
        jdbc.update("update device_commands set status = 'PENDING', attempts = 0, sent_at = null, "
                        + "last_publish_attempt_at = null where id = ?", command.getId());
        clearInvocations(publisher);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<Integer> first = pool.submit(() -> {
            ready.countDown();
            go.await();
            return dispatcher.dispatchPending();
        });
        Future<Integer> second = pool.submit(() -> {
            ready.countDown();
            go.await();
            return dispatcher.dispatchPending();
        });
        ready.await();
        go.countDown();

        assertThat(first.get(30, TimeUnit.SECONDS) + second.get(30, TimeUnit.SECONDS)).isEqualTo(1);
        pool.shutdown();
        assertThat(reload(command).getAttempts()).isEqualTo(1);
        verify(publisher, times(1)).publish(eq(Topics.commands(setup.deviceId())), eq(command.getPayload()));
    }

    @Test
    void stayThatKeepsTheKeyBecomesOverdueAndEndsWhenItIsReturned() throws Exception {
        Instant checkOut = Instant.now().minus(2, ChronoUnit.HOURS);
        Setup setup = setupStay(Instant.now().minus(3, ChronoUnit.HOURS), checkOut);
        //the stay is already over, so it is checked in directly, inside its own dates
        checkInDirectly(setup, Instant.now().minus(150, ChronoUnit.MINUTES));

        //inside the tolerance nothing happens
        reservations.markOverdue(Instant.now().minus(3, ChronoUnit.HOURS));
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_IN);

        int marked = reservations.markOverdue(Instant.now().minus(1, ChronoUnit.HOURS));
        assertThat(marked).isGreaterThanOrEqualTo(1);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.OVERDUE);
        assertThat(eventTypesOf(setup)).contains(EventType.KEY_NOT_RETURNED);

        sendEvent(setup, EventType.DOOR_OPENED, 1);
        sendEvent(setup, EventType.KEY_RETURNED, 1);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.OVERDUE);
        sendEvent(setup, EventType.DOOR_CLOSED, 1);
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.CHECKED_OUT);
    }

    @Test
    void repeatedWrongPinsCreateAnOwnerAlertWithoutStoringThePin() throws Exception {
        Setup setup = setupAroundNow();
        for (int i = 0; i < 6; i++) {
            scan(setup, "123456");
        }

        assertThat(eventTypesOf(setup)).contains(EventType.ACCESS_LOCKED_OUT);
        assertThat(jdbc.queryForObject("select count(*) from device_events where key_box_id = ? and detail like ?",
                Integer.class, UUID.fromString(setup.keyBoxId()), "%123456%")).isZero();
    }

    @Test
    void concurrentOverdueJobsTransitionAStayOnlyOnce() throws Exception {
        Instant checkOut = Instant.now().minus(2, ChronoUnit.HOURS);
        Setup setup = setupStay(Instant.now().minus(3, ChronoUnit.HOURS), checkOut);
        checkInDirectly(setup, Instant.now().minus(150, ChronoUnit.MINUTES));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<Integer> first = pool.submit(() -> {
            ready.countDown();
            go.await();
            return reservations.markOverdue(Instant.now().minus(1, ChronoUnit.HOURS));
        });
        Future<Integer> second = pool.submit(() -> {
            ready.countDown();
            go.await();
            return reservations.markOverdue(Instant.now().minus(1, ChronoUnit.HOURS));
        });
        ready.await();
        go.countDown();

        assertThat(first.get(30, TimeUnit.SECONDS) + second.get(30, TimeUnit.SECONDS)).isEqualTo(1);
        pool.shutdown();
        assertThat(reservationOf(setup).getStatus()).isEqualTo(ReservationStatus.OVERDUE);
    }

    @Test
    void cleanupRemovesOldIdsAndFinishedCommandsOnly() throws Exception {
        UUID oldId = UUID.randomUUID();
        UUID freshId = UUID.randomUUID();
        jdbc.update("insert into processed_messages (message_id, received_at) values (?, ?)",
                oldId, Timestamp.from(Instant.now().minus(8, ChronoUnit.DAYS)));
        jdbc.update("insert into processed_messages (message_id, received_at) values (?, ?)",
                freshId, Timestamp.from(Instant.now()));

        Setup setup = setupAroundNow();
        scan(setup, issueCode(setup));
        DeviceCommand command = latestCommand(setup);
        sendAck(setup, command.getId(), "OK");
        jdbc.update("update device_commands set created_at = ? where id = ?",
                Timestamp.from(Instant.now().minus(40, ChronoUnit.DAYS)), command.getId());

        cleanup.purge();

        assertThat(count("processed_messages", "message_id", oldId)).isZero();
        assertThat(count("processed_messages", "message_id", freshId)).isEqualTo(1);
        assertThat(commandRepository.findById(command.getId())).isEmpty();
    }

    @Test
    void concurrentCleanupJobsCanRunAgainstTheSameRetentionRows() throws Exception {
        UUID oldId = UUID.randomUUID();
        jdbc.update("insert into processed_messages (message_id, received_at) values (?, ?)",
                oldId, Timestamp.from(Instant.now().minus(8, ChronoUnit.DAYS)));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<?> first = pool.submit(() -> {
            ready.countDown();
            go.await();
            cleanup.purge();
            return null;
        });
        Future<?> second = pool.submit(() -> {
            ready.countDown();
            go.await();
            cleanup.purge();
            return null;
        });
        ready.await();
        go.countDown();

        first.get(30, TimeUnit.SECONDS);
        second.get(30, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(count("processed_messages", "message_id", oldId)).isZero();
    }

    private int count(String table, String column, UUID id) {
        return jdbc.queryForObject("select count(*) from " + table + " where " + column + " = ?", Integer.class, id);
    }

    //waits past the 1ms ack timeout, so the sent command is late like in production after 15s
    private void requeueLateCommands() throws InterruptedException {
        Thread.sleep(5);
        dispatcher.requeueUnacked();
    }
}
