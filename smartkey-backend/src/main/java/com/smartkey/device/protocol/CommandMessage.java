package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.smartkey.access.domain.AccessPhase;
import com.smartkey.device.domain.CommandType;

//server to box, fields that do not apply to a command type are left out of the json
//version and codes are used only by SYNC_CODES
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CommandMessage(UUID commandId, CommandType type, Integer slot, AccessPhase phase,
                             String reason, String source, Instant issuedAt, Instant expiresAt,
                             Long version, List<SyncCodeEntry> codes) {

    //source of an unlock that the owner started from the portal, there is no guest code phase
    public static final String SOURCE_OWNER = "OWNER";

    //source of an unlock that a staff rfid card caused, there is no guest code phase either
    public static final String SOURCE_STAFF = "STAFF";

    public static CommandMessage unlock(UUID commandId, int slot, AccessPhase phase, Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.UNLOCK, slot, phase, null, null, issuedAt, expiresAt, null, null);
    }

    public static CommandMessage ownerUnlock(UUID commandId, int slot, Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.UNLOCK, slot, null, null, SOURCE_OWNER, issuedAt, expiresAt,
                null, null);
    }

    public static CommandMessage staffUnlock(UUID commandId, int slot, Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.UNLOCK, slot, null, null, SOURCE_STAFF, issuedAt, expiresAt,
                null, null);
    }

    public static CommandMessage deny(UUID commandId, int slot, String reason, Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.DENY, slot, null, reason, null, issuedAt, expiresAt, null, null);
    }

    //the full list of live codes of the box, the box replaces its own list with it
    public static CommandMessage syncCodes(UUID commandId, long version, List<SyncCodeEntry> codes,
                                           Instant issuedAt, Instant expiresAt) {
        return new CommandMessage(commandId, CommandType.SYNC_CODES, null, null, null, null, issuedAt, expiresAt,
                version, codes);
    }
}
