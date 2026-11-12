package com.smartkey.device.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxMode;
import com.smartkey.device.service.KeyBoxView;

public record KeyBoxResponse(UUID id, String deviceId, String name, boolean online, Instant lastSeenAt,
                             KeyBoxMode mode, String firmwareVersion, List<SlotResponse> slots) {

    public static KeyBoxResponse from(KeyBoxView view) {
        KeyBox box = view.box();
        return new KeyBoxResponse(box.getId(), box.getDeviceId(), box.getName(), box.isOnline(),
                box.getLastSeenAt(), box.getMode(), box.getFirmwareVersion(),
                view.slots().stream().map(SlotResponse::from).toList());
    }
}
