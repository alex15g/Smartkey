package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.device.domain.CommandType;

//server to box, fields that do not apply to a command type are left out of the json
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CommandMessage(UUID commandId, CommandType type, Integer slot, AccessPhase phase,
                             String reason, String source, Instant issuedAt, Instant expiresAt) {

    //source of an unlock that the owner started from the portal, there is no guest code phase
    public static final String SOURCE_OWNER = "OWNER";

    public static CommandMessage unlock(UUID commandId, int slot, AccessPhase phase, Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.UNLOCK, slot, phase, null, null, issuedAt, expiresAt);
    }

    public static CommandMessage ownerUnlock(UUID commandId, int slot, Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.UNLOCK, slot, null, null, SOURCE_OWNER, issuedAt, expiresAt);
    }

    public static CommandMessage deny(UUID commandId, int slot, String reason, Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.DENY, slot, null, reason, null, issuedAt, expiresAt);
    }
}
