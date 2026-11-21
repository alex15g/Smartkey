package com.smartkey.access.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.smartkey.access.domain.StaffCard;

//no uid and no hash is ever listed
public record StaffCardResponse(UUID id, String label, List<UUID> cabinIds, String status, Instant createdAt,
                                Instant revokedAt, Instant lastUsedAt) {

    public static StaffCardResponse from(StaffCard card) {
        return new StaffCardResponse(card.getId(), card.getLabel(), card.getCabinIds().stream().sorted().toList(),
                card.isRevoked() ? "REVOKED" : "ACTIVE", card.getCreatedAt(), card.getRevokedAt(),
                card.getLastUsedAt());
    }
}
