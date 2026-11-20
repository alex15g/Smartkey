package com.smartkey.device.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface KeyBoxRepository extends JpaRepository<KeyBox, UUID> {

    Optional<KeyBox> findByDeviceId(String deviceId);

    Optional<KeyBox> findByIdAndOwnerId(UUID id, UUID ownerId);

    //serializes the changes of the offline code set of one box
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from KeyBox b where b.id = :id")
    Optional<KeyBox> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from KeyBox b where b.id = :id and b.ownerId = :ownerId")
    Optional<KeyBox> findByIdAndOwnerIdForUpdate(@Param("id") UUID id, @Param("ownerId") UUID ownerId);

    List<KeyBox> findByOwnerIdOrderByCreatedAtDesc(UUID ownerId);

    boolean existsByDeviceId(String deviceId);

    //boxes that claim to be online but did not say anything for a while
    @Query("""
            select b from KeyBox b
            where b.online = true and (b.lastSeenAt is null or b.lastSeenAt < :before)
            """)
    List<KeyBox> findOnlineSilentSince(@Param("before") Instant before);

    @Query(value = """
            select * from key_boxes
            where online = true and (last_seen_at is null or last_seen_at < :before)
            order by last_seen_at nulls first
            for update skip locked
            """, nativeQuery = true)
    List<KeyBox> lockOnlineSilentSince(@Param("before") Instant before);
}
