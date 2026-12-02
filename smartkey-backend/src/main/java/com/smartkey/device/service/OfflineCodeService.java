package com.smartkey.device.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.access.domain.AccessAttempt;
import com.smartkey.access.domain.AccessAttemptRepository;
import com.smartkey.access.service.CodeHasher;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.OfflineCode;
import com.smartkey.device.domain.OfflineCodeKind;
import com.smartkey.device.domain.OfflineCodeRepository;
import com.smartkey.device.domain.OpeningKind;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.device.protocol.EventMessage;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.security.ratelimit.RateLimitService;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

//backup codes for the degraded mode: the owner manages them, the box reports their use after a reconnect
//the pin is generated here, shown once and forgotten: only a pbkdf2 verifier and an hmac are stored
@Service
public class OfflineCodeService {

    private static final Logger log = LoggerFactory.getLogger(OfflineCodeService.class);
    private static final int PIN_BOUND = 100_000_000;
    private static final int MAX_GENERATION_TRIES = 10;
    private static final String OUTCOME_GRANTED = "GRANTED";
    private static final String SYNC_SCOPE = "sync-codes";
    private static final int SYNC_MAX = 5;
    private static final Duration SYNC_WINDOW = Duration.ofMinutes(5);

    private final KeyBoxRepository boxes;
    private final SlotRepository slots;
    private final OfflineCodeRepository codes;
    private final AccessAttemptRepository attempts;
    private final CodeHasher hasher;
    private final OfflineCodeProperties properties;
    private final CodeSyncService sync;
    private final DeviceEventRecorder recorder;
    private final OwnerAuditService audit;
    private final RateLimitService rateLimit;
    private final OfflineDoorCheck offlineDoors;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public OfflineCodeService(KeyBoxRepository boxes, SlotRepository slots, OfflineCodeRepository codes,
                              AccessAttemptRepository attempts, CodeHasher hasher, OfflineCodeProperties properties,
                              CodeSyncService sync, DeviceEventRecorder recorder, OwnerAuditService audit,
                              RateLimitService rateLimit, OfflineDoorCheck offlineDoors, Clock clock) {
        this.offlineDoors = offlineDoors;
        this.boxes = boxes;
        this.slots = slots;
        this.codes = codes;
        this.attempts = attempts;
        this.hasher = hasher;
        this.properties = properties;
        this.sync = sync;
        this.recorder = recorder;
        this.audit = audit;
        this.rateLimit = rateLimit;
        this.clock = clock;
    }

    @Transactional
    public CreatedBackupCode createBackup(UUID ownerId, UUID keyBoxId, int slotNumber, String label, Integer validDays) {
        KeyBox box = requireOwnedForUpdate(keyBoxId, ownerId);
        Slot slot = slots.findByKeyBoxIdAndSlotNumber(box.getId(), slotNumber)
                .orElseThrow(() -> new NotFoundException("slot not found: " + slotNumber));
        Instant now = clock.instant();
        if (codes.countActive(box.getId(), slotNumber, OfflineCodeKind.BACKUP, now) >= properties.maxBackupCodesPerSlot()) {
            throw new ConflictException("the slot already has the maximum number of backup codes");
        }
        Duration validity = validDays == null ? properties.backupValidity() : Duration.ofDays(validDays);
        String pin = generateUniquePin(box, slot);
        Pbkdf2Verifier.Verifier verifier = Pbkdf2Verifier.create(box.getDeviceId(), slotNumber, pin,
                properties.pbkdf2Iterations());
        long version = box.bumpCodesVersion();
        OfflineCode code = codes.save(new OfflineCode(box.getId(), slotNumber, slot.getCabinId(),
                OfflineCodeKind.BACKUP, cleanLabel(label), hasher.hash(slot.getCabinId(), box.getDeviceId(), pin),
                verifier.salt(), verifier.hash(), verifier.iterations(), now, now.plus(validity), version, now));
        audit.record(ownerId, "BACKUP_CODE_CREATED", "BACKUP_CODE", code.getId(),
                "box=" + box.getId() + " slot=" + slotNumber + " validUntil=" + code.getValidUntil());
        syncWhenOnline(box);
        return new CreatedBackupCode(code, pin);
    }

    @Transactional(readOnly = true)
    public List<BackupCodeView> list(UUID ownerId, UUID keyBoxId) {
        KeyBox box = boxes.findByIdAndOwnerId(keyBoxId, ownerId)
                .orElseThrow(() -> new NotFoundException("key box not found: " + keyBoxId));
        Instant now = clock.instant();
        return codes.findByKeyBoxIdOrderBySlotNumberAscCreatedAtDesc(box.getId()).stream()
                .map(code -> new BackupCodeView(code, code.statusAt(now),
                        box.getSyncedCodesVersion() >= code.getAddedInVersion()))
                .toList();
    }

    //revoking changes the code set, the box learns it with the next sync
    @Transactional
    public void revoke(UUID ownerId, UUID keyBoxId, UUID codeId) {
        KeyBox box = requireOwnedForUpdate(keyBoxId, ownerId);
        OfflineCode code = requireCode(box, codeId);
        if (code.getUsedAt() != null) {
            throw new ConflictException("the code was already used");
        }
        if (code.revoke(clock.instant())) {
            box.bumpCodesVersion();
            audit.record(ownerId, "BACKUP_CODE_REVOKED", "BACKUP_CODE", code.getId(),
                    "box=" + box.getId() + " slot=" + code.getSlotNumber());
            syncWhenOnline(box);
        }
    }

    //the owner confirms that an offline use was legitimate
    @Transactional
    public void review(UUID ownerId, UUID keyBoxId, UUID codeId) {
        KeyBox box = requireOwnedForUpdate(keyBoxId, ownerId);
        OfflineCode code = requireCode(box, codeId);
        if (code.getUsedAt() == null) {
            throw new ConflictException("the code was not used");
        }
        if (code.markReviewed(clock.instant())) {
            audit.record(ownerId, "BACKUP_CODE_REVIEWED", "BACKUP_CODE", code.getId(),
                    "box=" + box.getId() + " slot=" + code.getSlotNumber());
        }
    }

    //the owner asks for a push of the current list, an equal version already in flight is reused
    @Transactional
    public DeviceCommand requestSync(UUID ownerId, UUID keyBoxId) {
        KeyBox box = requireOwnedForUpdate(keyBoxId, ownerId);
        rateLimit.check(SYNC_SCOPE, ownerId.toString(), SYNC_MAX, SYNC_WINDOW);
        if (!box.isOnline()) {
            throw new ConflictException("the key box is offline");
        }
        DeviceCommand command = sync.queue(box);
        audit.record(ownerId, "CODES_SYNC_REQUESTED", "KEY_BOX", box.getId(),
                "version=" + box.getCodesVersion() + " command=" + command.getId());
        return command;
    }

    //runs in the transaction of the event: the first report of a code wins, a repeated one changes nothing
    @Transactional(propagation = Propagation.MANDATORY)
    public void onOfflineCodeUsed(KeyBox box, EventMessage event, Instant occurredAt) {
        KeyBox locked = boxes.findByIdForUpdate(box.getId()).orElse(box);
        OfflineCode code = event.codeRef() == null ? null
                : codes.findByIdAndKeyBoxIdForUpdate(event.codeRef(), box.getId()).orElse(null);
        boolean validReport = code != null && OUTCOME_GRANTED.equals(event.outcome())
                && (event.slot() == null || event.slot() == code.getSlotNumber());
        if (!validReport) {
            //the report has no valid code of this box, nothing is changed and the owner is told
            log.atWarn().addKeyValue("deviceId", box.getDeviceId()).log("offline code report refused");
            recorder.record(box, event.slot(), EventType.DEVICE_MESSAGE_REJECTED, occurredAt, null);
            return;
        }
        boolean revokedBefore = code.getRevokedAt() != null;
        if (!code.markUsed(occurredAt, event.syncVersion())) {
            log.debug("repeated offline code report ignored");
            return;
        }
        DeviceEvent report = recorder.record(box, code.getSlotNumber(), occurredAt, event);
        offlineDoors.onOfflineCodeReported(report);
        attempts.save(AccessAttempt.offlineGranted(code.getCabinId(), code.getId(), occurredAt));
        //the key removed and door closed that follow this report can check a guest in
        slots.beginOpening(box.getId(), code.getSlotNumber(), OpeningKind.OFFLINE_CODE);
        //an older list is not a reason to refuse, the box really opened with the code it had
        long currentVersion = locked.getCodesVersion();
        locked.bumpCodesVersion();
        audit.record(box.getOwnerId(), "BACKUP_CODE_USED", "BACKUP_CODE", code.getId(),
                "box=" + box.getId() + " slot=" + code.getSlotNumber() + " inWindow=" + inWindow(code, occurredAt)
                        + " afterRevocation=" + revokedBefore + listVersionText(event.syncVersion(), currentVersion));
        if (code.getKind() == OfflineCodeKind.BACKUP) {
            recorder.record(box, code.getSlotNumber(), EventType.BACKUP_CODE_USED, occurredAt, null);
        }
        syncWhenOnline(locked);
    }

    private String listVersionText(Long syncVersion, long currentVersion) {
        if (syncVersion == null) {
            return " syncVersion=unknown currentVersion=" + currentVersion;
        }
        return " syncVersion=" + syncVersion + " currentVersion=" + currentVersion
                + " olderList=" + (syncVersion < currentVersion);
    }

    private boolean inWindow(OfflineCode code, Instant at) {
        Duration tolerance = properties.clockTolerance();
        return !at.isBefore(code.getValidFrom().minus(tolerance)) && at.isBefore(code.getValidUntil().plus(tolerance));
    }

    private void syncWhenOnline(KeyBox box) {
        if (box.isOnline()) {
            sync.syncIfNeeded(box);
        }
    }

    private String generateUniquePin(KeyBox box, Slot slot) {
        for (int attempt = 0; attempt < MAX_GENERATION_TRIES; attempt++) {
            String pin = String.format("%08d", random.nextInt(PIN_BOUND));
            String hmac = hasher.hash(slot.getCabinId(), box.getDeviceId(), pin);
            if (!codes.existsByKeyBoxIdAndSlotNumberAndCodeHmacAndUsedAtIsNullAndRevokedAtIsNull(
                    box.getId(), slot.getSlotNumber(), hmac)) {
                return pin;
            }
        }
        throw new IllegalStateException("could not generate a free backup code");
    }

    private String cleanLabel(String label) {
        if (label == null || label.isBlank()) {
            return null;
        }
        return label.trim();
    }

    //a box of another owner looks like a box that does not exist, the row lock serializes the code set changes
    private KeyBox requireOwnedForUpdate(UUID keyBoxId, UUID ownerId) {
        return boxes.findByIdAndOwnerIdForUpdate(keyBoxId, ownerId)
                .orElseThrow(() -> new NotFoundException("key box not found: " + keyBoxId));
    }

    private OfflineCode requireCode(KeyBox box, UUID codeId) {
        return codes.findByIdAndKeyBoxId(codeId, box.getId())
                .orElseThrow(() -> new NotFoundException("backup code not found: " + codeId));
    }
}
