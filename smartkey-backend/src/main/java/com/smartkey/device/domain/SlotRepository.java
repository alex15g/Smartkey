package com.smartkey.device.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SlotRepository extends JpaRepository<Slot, UUID> {

    Optional<Slot> findByKeyBoxIdAndSlotNumber(UUID keyBoxId, int slotNumber);

    List<Slot> findByKeyBoxIdOrderBySlotNumber(UUID keyBoxId);

    List<Slot> findByKeyBoxIdInOrderBySlotNumber(Collection<UUID> keyBoxIds);

    boolean existsByCabinId(UUID cabinId);
}
