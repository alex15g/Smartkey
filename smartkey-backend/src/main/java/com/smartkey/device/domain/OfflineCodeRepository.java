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

public interface OfflineCodeRepository extends JpaRepository<OfflineCode, UUID> {

    Optional<OfflineCode> findByIdAndKeyBoxId(UUID id, UUID keyBoxId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from OfflineCode c where c.id = :id and c.keyBoxId = :keyBoxId")
    Optional<OfflineCode> findByIdAndKeyBoxIdForUpdate(@Param("id") UUID id, @Param("keyBoxId") UUID keyBoxId);

    List<OfflineCode> findByKeyBoxIdOrderBySlotNumberAscCreatedAtDesc(UUID keyBoxId);

    //the list that goes to the box: not used, not revoked, not expired
    @Query("""
            select c from OfflineCode c
            where c.keyBoxId = :keyBoxId and c.revokedAt is null and c.usedAt is null and c.validUntil > :now
            order by c.slotNumber, c.createdAt
            """)
    List<OfflineCode> findActive(@Param("keyBoxId") UUID keyBoxId, @Param("now") Instant now);

    @Query("""
            select count(c) from OfflineCode c
            where c.keyBoxId = :keyBoxId and c.slotNumber = :slotNumber and c.kind = :kind
              and c.revokedAt is null and c.usedAt is null and c.validUntil > :now
            """)
    long countActive(@Param("keyBoxId") UUID keyBoxId, @Param("slotNumber") int slotNumber,
                     @Param("kind") OfflineCodeKind kind, @Param("now") Instant now);

    boolean existsByKeyBoxIdAndSlotNumberAndCodeHmacAndUsedAtIsNullAndRevokedAtIsNull(
            UUID keyBoxId, int slotNumber, String codeHmac);
}
