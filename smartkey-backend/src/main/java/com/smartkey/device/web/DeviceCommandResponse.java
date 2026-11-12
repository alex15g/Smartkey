package com.smartkey.device.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;

public record DeviceCommandResponse(UUID id, CommandType type, Integer slotNumber, CommandStatus status,
                                    int attempts, Instant createdAt, Instant expiresAt, Instant ackedAt) {

    public static DeviceCommandResponse from(DeviceCommand command) {
        return new DeviceCommandResponse(command.getId(), command.getType(), command.getSlotNumber(),
                command.getStatus(), command.getAttempts(), command.getCreatedAt(), command.getExpiresAt(),
                command.getAckedAt());
    }
}
