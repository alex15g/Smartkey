package com.smartkey.access.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface StaffCardRepository extends JpaRepository<StaffCard, UUID> {

    Optional<StaffCard> findByUidHmacAndRevokedAtIsNull(String uidHmac);

    boolean existsByUidHmacAndRevokedAtIsNull(String uidHmac);

    List<StaffCard> findByOwnerIdOrderByCreatedAtDesc(UUID ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from StaffCard c where c.id = :id and c.ownerId = :ownerId")
    Optional<StaffCard> findByIdAndOwnerIdForUpdate(@Param("id") UUID id, @Param("ownerId") UUID ownerId);
}
