package com.smartkey.device.service;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.smartkey.access.service.CanonicalDeviceIdentityProvider;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.shared.error.NotFoundException;

@Component
public class KeyBoxDeviceIdentityProvider implements CanonicalDeviceIdentityProvider {

    private final SlotRepository slots;
    private final KeyBoxRepository boxes;

    public KeyBoxDeviceIdentityProvider(SlotRepository slots, KeyBoxRepository boxes) {
        this.slots = slots;
        this.boxes = boxes;
    }

    @Override
    public String requireDeviceIdForCabin(UUID cabinId) {
        var slot = slots.findByCabinId(cabinId)
                .orElseThrow(() -> new NotFoundException("cabin has no assigned key box"));
        return boxes.findById(slot.getKeyBoxId())
                .orElseThrow(() -> new NotFoundException("assigned key box was not found"))
                .getDeviceId();
    }
}
