package com.smartkey.device.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SlotRepository extends JpaRepository<Slot, UUID> {

    Optional<Slot> findByKeyBoxIdAndSlotNumber(UUID keyBoxId, int slotNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.keyBoxId = :keyBoxId and s.slotNumber = :slotNumber")
    Optional<Slot> findByKeyBoxIdAndSlotNumberForUpdate(@Param("keyBoxId") UUID keyBoxId,
                                                        @Param("slotNumber") int slotNumber);

    //a plain update touches only the opening columns, so it can not overwrite a key or door state saved meanwhile
    @Modifying
    @Query("""
            update Slot s set s.openingKind = :kind, s.openingKeyRemovedAt = null, s.openingDoorClosedAt = null
            where s.keyBoxId = :keyBoxId and s.slotNumber = :slotNumber
            """)
    int beginOpening(@Param("keyBoxId") UUID keyBoxId, @Param("slotNumber") int slotNumber,
                     @Param("kind") OpeningKind kind);

    //doors that are open now on boxes that are connected and in normal mode
    @Query("""
            select s from Slot s where s.doorState = com.smartkey.device.domain.DoorState.OPEN
              and s.keyBoxId in (select b.id from KeyBox b where b.online = true
                                 and b.mode = com.smartkey.device.domain.KeyBoxMode.ONLINE)
            """)
    List<Slot> findOpenOnOnlineBoxes();

    Optional<Slot> findByCabinId(UUID cabinId);

    List<Slot> findByKeyBoxIdOrderBySlotNumber(UUID keyBoxId);

    List<Slot> findByKeyBoxIdInOrderBySlotNumber(Collection<UUID> keyBoxIds);

    boolean existsByCabinId(UUID cabinId);
}
