package com.smartkey.cabin.service;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.smartkey.cabin.domain.CabinPhoto;
import com.smartkey.cabin.domain.CabinPhotoRepository;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class CabinPhotoService {

    public static final int MAX_PHOTOS_PER_CABIN = 100;

    private final CabinRepository cabins;
    private final CabinPhotoRepository photos;
    private final LocalCabinPhotoStorage storage;
    private final OwnerAuditService audit;
    private final Clock clock;

    public CabinPhotoService(CabinRepository cabins, CabinPhotoRepository photos,
                             LocalCabinPhotoStorage storage, OwnerAuditService audit, Clock clock) {
        this.cabins = cabins;
        this.photos = photos;
        this.storage = storage;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public CabinPhotoView upload(UUID ownerId, UUID cabinId, MultipartFile file) {
        var cabin = cabins.findOwnedByIdForUpdate(cabinId, ownerId)
                .orElseThrow(() -> new NotFoundException("cabin not found"));
        long photoCount = photos.countByCabinId(cabinId);
        if (photoCount >= MAX_PHOTOS_PER_CABIN) {
            throw new BusinessRuleException("a cabin can have at most 100 images");
        }
        var stored = storage.store(file);
        registerRollbackDelete(stored.storageKey());
        int order = (int) photoCount;
        CabinPhoto photo = photos.save(new CabinPhoto(UUID.randomUUID(), cabin, stored.storageKey(),
                stored.contentType(), stored.size(), order, clock.instant()));
        audit.record(ownerId, "CABIN_PHOTO_ADDED", "CABIN_PHOTO", photo.getId(),
                "cabin=" + cabinId + " photos=" + (photoCount + 1));
        return ownerView(photo);
    }

    @Transactional(readOnly = true)
    public List<CabinPhotoView> listForOwner(UUID ownerId, UUID cabinId) {
        cabins.findByIdAndPropertyOwnerId(cabinId, ownerId)
                .orElseThrow(() -> new NotFoundException("cabin not found"));
        return photos.findAllByCabinIdOrderBySortOrderAsc(cabinId).stream().map(this::ownerView).toList();
    }

    @Transactional(readOnly = true)
    public ImageContent ownerImage(UUID ownerId, UUID cabinId, UUID photoId) {
        cabins.findByIdAndPropertyOwnerId(cabinId, ownerId)
                .orElseThrow(() -> new NotFoundException("image not found"));
        CabinPhoto photo = photos.findByIdAndCabinId(photoId, cabinId)
                .orElseThrow(() -> new NotFoundException("image not found"));
        return new ImageContent(photo.getContentType(), storage.read(photo.getStorageKey()));
    }

    @Transactional
    public void delete(UUID ownerId, UUID cabinId, UUID photoId) {
        cabins.findOwnedByIdForUpdate(cabinId, ownerId)
                .orElseThrow(() -> new NotFoundException("cabin not found"));
        CabinPhoto photo = photos.findByIdAndCabinId(photoId, cabinId)
                .orElseThrow(() -> new NotFoundException("image not found"));
        String key = photo.getStorageKey();
        photos.delete(photo);
        photos.flush();
        List<CabinPhoto> remaining = photos.findAllByCabinIdOrderBySortOrderAsc(cabinId);
        moveToTemporaryOrder(remaining);
        photos.saveAllAndFlush(remaining);
        for (int index = 0; index < remaining.size(); index++) remaining.get(index).setSortOrder(index);
        photos.saveAllAndFlush(remaining);
        audit.record(ownerId, "CABIN_PHOTO_DELETED", "CABIN_PHOTO", photoId,
                "cabin=" + cabinId + " photos=" + remaining.size());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() { storage.delete(key); }
        });
    }

    @Transactional
    public List<CabinPhotoView> reorder(UUID ownerId, UUID cabinId, List<UUID> orderedIds) {
        cabins.findOwnedByIdForUpdate(cabinId, ownerId)
                .orElseThrow(() -> new NotFoundException("cabin not found"));
        List<CabinPhoto> current = photos.findAllByCabinIdOrderBySortOrderAsc(cabinId);
        if (orderedIds.size() != current.size() || new HashSet<>(orderedIds).size() != orderedIds.size()
                || !new HashSet<>(orderedIds).equals(current.stream().map(CabinPhoto::getId)
                        .collect(java.util.stream.Collectors.toSet()))) {
            throw new BusinessRuleException("photo order must include each cabin image exactly once");
        }
        moveToTemporaryOrder(current);
        photos.saveAllAndFlush(current);
        for (int index = 0; index < orderedIds.size(); index++) {
            UUID id = orderedIds.get(index);
            current.stream().filter(photo -> photo.getId().equals(id)).findFirst().orElseThrow()
                    .setSortOrder(index);
        }
        photos.saveAllAndFlush(current);
        audit.record(ownerId, "CABIN_PHOTOS_REORDERED", "CABIN", cabinId, "photos=" + current.size());
        return photos.findAllByCabinIdOrderBySortOrderAsc(cabinId).stream().map(this::ownerView).toList();
    }

    @Transactional(readOnly = true)
    public ImageContent publicImage(UUID photoId) {
        CabinPhoto photo = photos.findById(photoId).filter(item -> item.getCabin().isActive()
                && item.getCabin().getProperty() != null && item.getCabin().getProperty().isPublicVisible())
                .orElseThrow(() -> new NotFoundException("image not found"));
        return new ImageContent(photo.getContentType(), storage.read(photo.getStorageKey()));
    }

    private void moveToTemporaryOrder(List<CabinPhoto> photosToMove) {
        int offset = photosToMove.size() + 1;
        photosToMove.forEach(photo -> photo.setSortOrder(photo.getSortOrder() + offset));
    }

    private void registerRollbackDelete(String storageKey) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) storage.delete(storageKey);
            }
        });
    }

    private CabinPhotoView ownerView(CabinPhoto photo) {
        return new CabinPhotoView(photo.getId(), "/api/cabins/" + photo.getCabin().getId() + "/images/"
                + photo.getId(), photo.getContentType(), photo.getFileSize(), photo.getSortOrder());
    }

    public record ImageContent(String contentType, byte[] content) { }
}
