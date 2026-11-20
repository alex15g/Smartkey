package com.smartkey.device.web;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.domain.OfflineCodeKind;
import com.smartkey.device.domain.OfflineCodeStatus;
import com.smartkey.device.service.BackupCodeView;

//no pin, hash or salt is ever listed
public record BackupCodeResponse(UUID id, int slotNumber, OfflineCodeKind kind, String label,
                                 OfflineCodeStatus status, boolean needsReview, boolean synced,
                                 Instant validFrom, Instant validUntil, Instant usedAt, Instant createdAt) {

    public static BackupCodeResponse from(BackupCodeView view) {
        var code = view.code();
        return new BackupCodeResponse(code.getId(), code.getSlotNumber(), code.getKind(), code.getLabel(),
                view.status(), code.isNeedsReview(), view.synced(), code.getValidFrom(), code.getValidUntil(),
                code.getUsedAt(), code.getCreatedAt());
    }
}
