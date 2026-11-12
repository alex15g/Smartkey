package com.smartkey.device.protocol;

import java.util.List;
import java.util.Optional;

//smartkey/devices/{deviceId}/scan|commands|acks|events|status
public final class Topics {

    private static final String ROOT = "smartkey/devices/";

    private Topics() {
    }

    public static String commands(String deviceId) {
        return ROOT + deviceId + "/" + Channel.COMMANDS.segment();
    }

    public static String of(String deviceId, Channel channel) {
        return ROOT + deviceId + "/" + channel.segment();
    }

    //what the backend listens to, the box publishes on all of them
    public static List<String> inboundFilters() {
        return List.of(
                ROOT + "+/" + Channel.SCAN.segment(),
                ROOT + "+/" + Channel.ACKS.segment(),
                ROOT + "+/" + Channel.EVENTS.segment(),
                ROOT + "+/" + Channel.STATUS.segment());
    }

    public static Optional<DeviceTopic> parse(String topic) {
        if (topic == null || !topic.startsWith(ROOT)) {
            return Optional.empty();
        }
        String[] parts = topic.substring(ROOT.length()).split("/", -1);
        if (parts.length != 2 || parts[0].isBlank()) {
            return Optional.empty();
        }
        return Channel.fromSegment(parts[1]).map(channel -> new DeviceTopic(parts[0], channel));
    }
}
