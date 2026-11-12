package com.smartkey.device.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SlotRepository extends JpaRepository<Slot, UUID> {

    Optional<Slot> findByKeyBoxIdAndSlotNumber(UUID keyBoxId, int slotNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.keyBoxId = :keyBoxId and s.slotNumber = :slotNumber")
    Optional<Slot> findByKeyBoxIdAndSlotNumberForUpdate(@Param("keyBoxId") UUID keyBoxId,
                                                        @Param("slotNumber") int slotNumber);

    Optional<Slot> findByCabinId(UUID cabinId);

    List<Slot> findByKeyBoxIdOrderBySlotNumber(UUID keyBoxId);

    List<Slot> findByKeyBoxIdInOrderBySlotNumber(Collection<UUID> keyBoxIds);

    boolean existsByCabinId(UUID cabinId);
}
