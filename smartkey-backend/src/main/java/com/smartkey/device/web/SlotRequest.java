package com.smartkey.device.web;

import java.util.UUID;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record SlotRequest(
        @Min(1) int slotNumber,
        @NotNull UUID cabinId) {
}
