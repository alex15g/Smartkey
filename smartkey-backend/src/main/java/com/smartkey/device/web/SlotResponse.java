package com.smartkey.device.web;

import java.util.UUID;

import com.smartkey.device.domain.DoorState;
import com.smartkey.device.domain.KeyState;
import com.smartkey.device.domain.Slot;

public record SlotResponse(int slotNumber, UUID cabinId, KeyState keyState, DoorState doorState) {

    public static SlotResponse from(Slot slot) {
        return new SlotResponse(slot.getSlotNumber(), slot.getCabinId(), slot.getKeyState(), slot.getDoorState());
    }
}
