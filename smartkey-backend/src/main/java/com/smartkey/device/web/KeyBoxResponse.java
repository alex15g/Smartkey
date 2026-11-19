package com.smartkey.device.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.service.KeyBoxView;

//mqttCredentials is filled only in the registration answer, the password is shown that one time
public record KeyBoxResponse(UUID id, String deviceId, String name, boolean online, Instant lastSeenAt,
                             KeyBoxMode mode, String firmwareVersion, List<SlotResponse> slots,
                             MqttCredentialsResponse mqttCredentials) {

    public static KeyBoxResponse from(KeyBoxView view) {
        return withCredentials(view, null);
    }

    public static KeyBoxResponse withCredentials(KeyBoxView view, MqttCredentialsResponse credentials) {
        KeyBox box = view.box();
        return new KeyBoxResponse(box.getId(), box.getDeviceId(), box.getName(), box.isOnline(),
                box.getLastSeenAt(), box.getMode(), box.getFirmwareVersion(),
                view.slots().stream().map(SlotResponse::from).toList(), credentials);
    }
}
