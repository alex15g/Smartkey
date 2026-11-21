package com.smartkey.access.domain;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

//an rfid card of the staff, only an hmac of the uid is kept, never the uid
@Entity
@Table(name = "staff_rfid_cards")
public class StaffCard {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(nullable = false, length = 60)
    private String label;

    @Column(name = "uid_hmac", nullable = false, updatable = false, length = 64)
    private String uidHmac;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "staff_rfid_card_cabins", joinColumns = @JoinColumn(name = "card_id"))
    @Column(name = "cabin_id", nullable = false)
    private Set<UUID> cabinIds = new HashSet<>();

    protected StaffCard() {
        //for jpa
    }

    public StaffCard(UUID ownerId, String label, String uidHmac, Set<UUID> cabinIds, Instant createdAt) {
        this.ownerId = ownerId;
        this.label = label;
        this.uidHmac = uidHmac;
        this.cabinIds.addAll(cabinIds);
        this.createdAt = createdAt;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean opensCabin(UUID cabinId) {
        return cabinIds.contains(cabinId);
    }

    //false when it was already revoked, so a repeated call changes nothing
    public boolean revoke(Instant now) {
        if (revokedAt != null) {
            return false;
        }
        this.revokedAt = now;
        return true;
    }

    public void update(String label, Set<UUID> cabinIds) {
        this.label = label;
        this.cabinIds.clear();
        this.cabinIds.addAll(cabinIds);
    }

    public void markUsed(Instant now) {
        this.lastUsedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getLabel() {
        return label;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public Set<UUID> getCabinIds() {
        return Set.copyOf(cabinIds);
    }
}
