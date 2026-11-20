package com.smartkey.device.protocol;

import java.time.Instant;
import java.util.UUID;

import com.smartkey.device.domain.OfflineCodeKind;

//one code of the SYNC_CODES list, the box verifies a typed pin against salt and hash
//the pin itself never leaves the backend
public record SyncCodeEntry(UUID codeRef, int slot, OfflineCodeKind kind, String algorithm, int iterations,
                            String salt, String hash, Instant validFrom, Instant validUntil) {

    public static final String ALGORITHM = "PBKDF2-HMAC-SHA256";
}
