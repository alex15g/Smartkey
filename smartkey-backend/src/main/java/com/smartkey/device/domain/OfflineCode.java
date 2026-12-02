package com.smartkey.device.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

//a code that the box can verify without the backend, only verification data is kept, never the pin
//the id is the code reference that travels to the box and back
@Entity
@Table(name = "offline_codes")
public class OfflineCode {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "key_box_id", nullable = false, updatable = false)
    private UUID keyBoxId;

    @Column(name = "slot_number", nullable = false, updatable = false)
    private int slotNumber;

    @Column(name = "cabin_id", nullable = false, updatable = false)
    private UUID cabinId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private OfflineCodeKind kind;

    @Column(length = 60, updatable = false)
    private String label;

    @Column(name = "code_hmac", nullable = false, updatable = false, length = 64)
    private String codeHmac;

    @Column(name = "pbkdf2_salt", nullable = false, updatable = false, length = 64)
    private String pbkdf2Salt;

    @Column(name = "pbkdf2_hash", nullable = false, updatable = false, length = 64)
    private String pbkdf2Hash;

    @Column(name = "pbkdf2_iterations", nullable = false, updatable = false)
    private int pbkdf2Iterations;

    @Column(name = "valid_from", nullable = false, updatable = false)
    private Instant validFrom;

    @Column(name = "valid_until", nullable = false, updatable = false)
    private Instant validUntil;

    @Column(name = "added_in_version", nullable = false, updatable = false)
    private long addedInVersion;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "used_sync_version")
    private Long usedSyncVersion;

    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OfflineCode() {
        //for jpa
    }

    public OfflineCode(UUID keyBoxId, int slotNumber, UUID cabinId, OfflineCodeKind kind, String label,
                       String codeHmac, String pbkdf2Salt, String pbkdf2Hash, int pbkdf2Iterations,
                       Instant validFrom, Instant validUntil, long addedInVersion, Instant createdAt) {
        this.keyBoxId = keyBoxId;
        this.slotNumber = slotNumber;
        this.cabinId = cabinId;
        this.kind = kind;
        this.label = label;
        this.codeHmac = codeHmac;
        this.pbkdf2Salt = pbkdf2Salt;
        this.pbkdf2Hash = pbkdf2Hash;
        this.pbkdf2Iterations = pbkdf2Iterations;
        this.validFrom = validFrom;
        this.validUntil = validUntil;
        this.addedInVersion = addedInVersion;
        this.createdAt = createdAt;
    }

    public OfflineCodeStatus statusAt(Instant now) {
        //a use is shown even when the code was revoked before the box heard about it
        if (usedAt != null) {
            return OfflineCodeStatus.USED;
        }
        if (revokedAt != null) {
            return OfflineCodeStatus.REVOKED;
        }
        return now.isBefore(validUntil) ? OfflineCodeStatus.ACTIVE : OfflineCodeStatus.EXPIRED;
    }

    //a code belongs in the list of the box only while it can still open the door
    public boolean isActiveAt(Instant now) {
        return statusAt(now) == OfflineCodeStatus.ACTIVE;
    }

    //was the box clock inside the validity window when the code was used
    public boolean coversInstant(Instant moment) {
        return !moment.isBefore(validFrom) && moment.isBefore(validUntil);
    }

    //a code works once, the first report wins and a repeated one changes nothing
    public boolean markUsed(Instant at) {
        return markUsed(at, null);
    }

    //the list version is the one the box had when it accepted the code, unknown for an older firmware
    public boolean markUsed(Instant at, Long syncVersion) {
        if (usedAt != null) {
            return false;
        }
        this.usedAt = at;
        this.usedSyncVersion = syncVersion;
        this.needsReview = true;
        return true;
    }

    public Long getUsedSyncVersion() {
        return usedSyncVersion;
    }

    //only a live code can be revoked, returns false when nothing changed
    public boolean revoke(Instant now) {
        if (revokedAt != null || usedAt != null) {
            return false;
        }
        this.revokedAt = now;
        return true;
    }

    //the owner confirms that the use was legitimate
    public boolean markReviewed(Instant now) {
        if (usedAt == null || !needsReview) {
            return false;
        }
        this.needsReview = false;
        this.reviewedAt = now;
        return true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getKeyBoxId() {
        return keyBoxId;
    }

    public int getSlotNumber() {
        return slotNumber;
    }

    public UUID getCabinId() {
        return cabinId;
    }

    public OfflineCodeKind getKind() {
        return kind;
    }

    public String getLabel() {
        return label;
    }

    public String getCodeHmac() {
        return codeHmac;
    }

    public String getPbkdf2Salt() {
        return pbkdf2Salt;
    }

    public String getPbkdf2Hash() {
        return pbkdf2Hash;
    }

    public int getPbkdf2Iterations() {
        return pbkdf2Iterations;
    }

    public Instant getValidFrom() {
        return validFrom;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    public long getAddedInVersion() {
        return addedInVersion;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public boolean isNeedsReview() {
        return needsReview;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
