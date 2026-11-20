package com.smartkey.device.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.service.CreatedBackupCode;

//the only answer that carries the pin, it is shown once
public record CreatedBackupCodeResponse(UUID id, int slotNumber, String label, String code,
                                        Instant validFrom, Instant validUntil) {

    public static CreatedBackupCodeResponse from(CreatedBackupCode created) {
        var code = created.code();
        return new CreatedBackupCodeResponse(code.getId(), code.getSlotNumber(), code.getLabel(), created.pin(),
                code.getValidFrom(), code.getValidUntil());
    }
}
