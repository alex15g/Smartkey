package com.smartkey.cabin.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "cabin_photos")
public class CabinPhoto {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cabin_id", nullable = false)
    private Cabin cabin;

    @Column(name = "storage_key", nullable = false, unique = true, length = 80)
    private String storageKey;

    @Column(name = "content_type", nullable = false, length = 40)
    private String contentType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CabinPhoto() {
    }

    public CabinPhoto(UUID id, Cabin cabin, String storageKey, String contentType, long fileSize,
                      int sortOrder, Instant createdAt) {
        this.id = id;
        this.cabin = cabin;
        this.storageKey = storageKey;
        this.contentType = contentType;
        this.fileSize = fileSize;
        this.sortOrder = sortOrder;
        this.createdAt = createdAt;
    }

    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public UUID getId() { return id; }
    public Cabin getCabin() { return cabin; }
    public String getStorageKey() { return storageKey; }
    public String getContentType() { return contentType; }
    public long getFileSize() { return fileSize; }
    public int getSortOrder() { return sortOrder; }
}
