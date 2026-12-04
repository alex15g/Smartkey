package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.smartkey.device.domain.EventType;
import com.smartkey.device.service.DeviceEventRecorder;
import com.smartkey.device.service.DoorAlertProperties;
import com.smartkey.device.service.DoorLeftOpenWatchdog;

//the watchdog gets the current moment as a parameter, so every case runs on a fixed clock
class DoorLeftOpenIntegrationTest extends DeviceTestSupport {

    private static final String ONLINE = "{\"online\":true,\"mode\":\"ONLINE\"}";

    @Autowired
    private DoorLeftOpenWatchdog watchdog;

    @Autowired
    private DeviceEventRecorder recorder;

    @Autowired
    private Clock clock;

    @Autowired
    private TransactionTemplate transactions;

    @Test
    void doorOpenFor4m59sDoesNotAlertAndExactlyFiveMinutesDoes() throws Exception {
        Setup setup = onlineBox();
        Instant openedAt = hourAgo();
        sendEvent(setup, EventType.DOOR_OPENED, 1, openedAt);

        watchdog.alertDoorsLeftOpen(openedAt.plusSeconds(299));
        assertThat(alertsOf(setup)).isZero();

        watchdog.alertDoorsLeftOpen(openedAt.plusSeconds(300));
        assertThat(alertsOf(setup)).isEqualTo(1);
        assertThat(notificationsOf(setup)).isEqualTo(1);
    }

    @Test
    void oneEpisodeProducesOneAlertAndOneNotification() throws Exception {
        Setup setup = onlineBox();
        Instant openedAt = hourAgo();
        sendEvent(setup, EventType.DOOR_OPENED, 1, openedAt);

        watchdog.alertDoorsLeftOpen(openedAt.plus(6, ChronoUnit.MINUTES));
        watchdog.alertDoorsLeftOpen(openedAt.plus(7, ChronoUnit.MINUTES));
        watchdog.alertDoorsLeftOpen(openedAt.plus(30, ChronoUnit.MINUTES));

        assertThat(alertsOf(setup)).isEqualTo(1);
        assertThat(notificationsOf(setup)).isEqualTo(1);
    }

    @Test
    void doorCloseEndsTheEpisodeAndANewLongOpeningAlertsAgain() throws Exception {
        Setup setup = onlineBox();
        Instant openedAt = hourAgo();
        sendEvent(setup, EventType.DOOR_OPENED, 1, openedAt);
        watchdog.alertDoorsLeftOpen(openedAt.plus(5, ChronoUnit.MINUTES));
        assertThat(alertsOf(setup)).isEqualTo(1);

        sendEvent(setup, EventType.DOOR_CLOSED, 1, openedAt.plus(8, ChronoUnit.MINUTES));
        watchdog.alertDoorsLeftOpen(openedAt.plus(40, ChronoUnit.MINUTES));
        assertThat(alertsOf(setup)).isEqualTo(1);

        Instant reopenedAt = openedAt.plus(10, ChronoUnit.MINUTES);
        sendEvent(setup, EventType.DOOR_OPENED, 1, reopenedAt);
        watchdog.alertDoorsLeftOpen(reopenedAt.plusSeconds(299));
        assertThat(alertsOf(setup)).isEqualTo(1);
        watchdog.alertDoorsLeftOpen(reopenedAt.plusSeconds(300));
        watchdog.alertDoorsLeftOpen(reopenedAt.plus(20, ChronoUnit.MINUTES));

        assertThat(alertsOf(setup)).isEqualTo(2);
        assertThat(notificationsOf(setup)).isEqualTo(2);
    }

    //the scheduler calls the method without a moment on the spring bean, it must run in a transaction
    @Test
    void schedulerEntryPointAlertsThroughTheSpringBean() throws Exception {
        Setup setup = onlineBox();
        sendEvent(setup, EventType.DOOR_OPENED, 1, hourAgo());

        watchdog.alertDoorsLeftOpen();
        watchdog.alertDoorsLeftOpen();

        assertThat(alertsOf(setup)).isEqualTo(1);
        assertThat(notificationsOf(setup)).isEqualTo(1);
    }

    @Test
    void doorClosedBeforeTheLimitNeverAlerts() throws Exception {
        Setup setup = onlineBox();
        Instant openedAt = hourAgo();
        sendEvent(setup, EventType.DOOR_OPENED, 1, openedAt);
        sendEvent(setup, EventType.DOOR_CLOSED, 1, openedAt.plusSeconds(120));

        watchdog.alertDoorsLeftOpen(openedAt.plus(30, ChronoUnit.MINUTES));

        assertThat(alertsOf(setup)).isZero();
    }

    @Test
    void offlineBoxDoesNotAlert() throws Exception {
        Setup setup = onlineBox();
        Instant openedAt = hourAgo();
        sendEvent(setup, EventType.DOOR_OPENED, 1, openedAt);
        sendStatus(setup, "{\"online\":false}");
        assertThat(boxOf(setup).isOnline()).isFalse();

        watchdog.alertDoorsLeftOpen(openedAt.plus(30, ChronoUnit.MINUTES));

        assertThat(alertsOf(setup)).isZero();
    }

    @Test
    void degradedBoxDoesNotAlertOnADoorStateItCannotConfirm() throws Exception {
        Setup setup = onlineBox();
        Instant openedAt = hourAgo();
        sendEvent(setup, EventType.DOOR_OPENED, 1, openedAt);
        sendStatus(setup, "{\"online\":true,\"mode\":\"DEGRADED\"}");
        assertThat(boxOf(setup).getMode().name()).isEqualTo("DEGRADED");

        watchdog.alertDoorsLeftOpen(openedAt.plus(30, ChronoUnit.MINUTES));

        assertThat(alertsOf(setup)).isZero();
    }

    @Test
    void twoBoxesAreIndependent() throws Exception {
        Setup first = onlineBox();
        Setup second = onlineBox();
        Instant firstOpenedAt = hourAgo();
        Instant secondOpenedAt = firstOpenedAt.plus(3, ChronoUnit.MINUTES);
        sendEvent(first, EventType.DOOR_OPENED, 1, firstOpenedAt);
        sendEvent(second, EventType.DOOR_OPENED, 1, secondOpenedAt);

        watchdog.alertDoorsLeftOpen(firstOpenedAt.plus(5, ChronoUnit.MINUTES));
        assertThat(alertsOf(first)).isEqualTo(1);
        assertThat(alertsOf(second)).isZero();

        watchdog.alertDoorsLeftOpen(secondOpenedAt.plus(5, ChronoUnit.MINUTES));
        assertThat(alertsOf(first)).isEqualTo(1);
        assertThat(alertsOf(second)).isEqualTo(1);
        assertThat(notificationsOf(first)).isEqualTo(1);
        assertThat(notificationsOf(second)).isEqualTo(1);
    }

    @Test
    void alertLimitComesFromTheConfiguration() throws Exception {
        Setup setup = onlineBox();
        Instant openedAt = hourAgo();
        sendEvent(setup, EventType.DOOR_OPENED, 1, openedAt);
        DoorLeftOpenWatchdog tenMinutes = new DoorLeftOpenWatchdog(slotRepository, boxRepository, eventRepository,
                recorder, new DoorAlertProperties(Duration.ofMinutes(10)), clock);

        //the instance is not a spring proxy, so the transaction is opened here
        transactions.executeWithoutResult(status -> tenMinutes.alertDoorsLeftOpen(openedAt.plus(9, ChronoUnit.MINUTES)));
        assertThat(alertsOf(setup)).isZero();
        transactions.executeWithoutResult(status -> tenMinutes.alertDoorsLeftOpen(openedAt.plus(10, ChronoUnit.MINUTES)));
        assertThat(alertsOf(setup)).isEqualTo(1);
    }

    @Test
    void limitMustBePositive() {
        assertThatThrownBy(() -> new DoorAlertProperties(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DoorAlertProperties(null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new DoorAlertProperties(Duration.ofMinutes(5)).openLimit()).isEqualTo(Duration.ofMinutes(5));
    }

    private Setup onlineBox() throws Exception {
        Setup setup = setupAroundNow();
        sendStatus(setup, ONLINE);
        assertThat(boxOf(setup).isOnline()).isTrue();
        return setup;
    }

    private Instant hourAgo() {
        //whole seconds, so the database rounding of the timestamp can not move the exact limit
        return Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    }

    private long alertsOf(Setup setup) {
        return eventTypesOf(setup).stream().filter(type -> type == EventType.DOOR_LEFT_OPEN).count();
    }

    private int notificationsOf(Setup setup) {
        return jdbc.queryForObject("select count(*) from owner_notifications where category = 'DEVICE_DOOR_LEFT_OPEN' "
                + "and entity_id = ?", Integer.class, UUID.fromString(setup.keyBoxId()));
    }
}
