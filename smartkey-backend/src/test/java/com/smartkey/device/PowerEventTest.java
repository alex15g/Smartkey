package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.smartkey.device.domain.EventType;

//the supply events of the box: who must hear about them (no database needed)
class PowerEventTest {

    @Test
    void powerLostIsAnAlertForTheOwner() {
        assertThat(EventType.POWER_LOST.isAlert()).isTrue();
        assertThat(EventType.POWER_LOST.isOwnerNotice()).isFalse();
    }

    @Test
    void lowBatteryIsAnAlertForTheOwner() {
        assertThat(EventType.BATTERY_LOW.isAlert()).isTrue();
        assertThat(EventType.BATTERY_LOW.isOwnerNotice()).isFalse();
    }

    @Test
    void powerRestoredIsOnlyANoticeInThePortal() {
        assertThat(EventType.POWER_RESTORED.isAlert()).isFalse();
        assertThat(EventType.POWER_RESTORED.isOwnerNotice()).isTrue();
    }

    @Test
    void otherEventsAreNotPowerNotices() {
        assertThat(EventType.POWER_LOST.isOwnerNotice()).isFalse();
        assertThat(EventType.TAMPER.isOwnerNotice()).isFalse();
        assertThat(EventType.DOOR_OPENED.isOwnerNotice()).isFalse();
    }
}
