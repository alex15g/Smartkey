package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.DeviceTopic;
import com.smartkey.device.protocol.Topics;

class TopicsTest {

    @Test
    void commandTopicContainsTheDeviceId() {
        assertThat(Topics.commands("box-1")).isEqualTo("smartkey/devices/box-1/commands");
    }

    @Test
    void parsesEveryChannel() {
        for (Channel channel : Channel.values()) {
            assertThat(Topics.parse(Topics.of("box-1", channel)))
                    .contains(new DeviceTopic("box-1", channel));
        }
    }

    @Test
    void rejectsTopicsThatAreNotOurs() {
        assertThat(Topics.parse("other/devices/box-1/scan")).isEmpty();
        assertThat(Topics.parse("smartkey/devices/box-1")).isEmpty();
        assertThat(Topics.parse("smartkey/devices//scan")).isEmpty();
        assertThat(Topics.parse("smartkey/devices/box-1/unknown")).isEmpty();
        assertThat(Topics.parse("smartkey/devices/box-1/scan/extra")).isEmpty();
        assertThat(Topics.parse(null)).isEmpty();
    }

    @Test
    void backendListensOnlyToWhatTheBoxPublishes() {
        assertThat(Topics.inboundFilters()).containsExactlyInAnyOrder(
                "smartkey/devices/+/scan", "smartkey/devices/+/acks",
                "smartkey/devices/+/events", "smartkey/devices/+/status");
    }
}
