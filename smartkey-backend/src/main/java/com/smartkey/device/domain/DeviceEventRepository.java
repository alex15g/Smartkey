package com.smartkey.device.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceEventRepository extends JpaRepository<DeviceEvent, UUID> {

    List<DeviceEvent> findByKeyBoxIdOrderByOccurredAtDesc(UUID keyBoxId, Pageable pageable);

    List<DeviceEvent> findByKeyBoxIdOrderByOccurredAtDescIdDesc(UUID keyBoxId, Pageable pageable);

    Optional<DeviceEvent> findFirstByKeyBoxIdAndSlotNumberOrderByOccurredAtDesc(UUID keyBoxId, Integer slotNumber);

    Optional<DeviceEvent> findFirstByKeyBoxIdAndSlotNumberAndTypeInOrderByOccurredAtDesc(
            UUID keyBoxId, Integer slotNumber, Collection<EventType> types);

    @Query("""
            select e from DeviceEvent e where e.keyBoxId = :keyBoxId
              and (e.occurredAt < :beforeAt or (e.occurredAt = :beforeAt and e.id < :beforeId))
            order by e.occurredAt desc, e.id desc
            """)
    List<DeviceEvent> findPageBefore(@Param("keyBoxId") UUID keyBoxId,
                                     @Param("beforeAt") Instant beforeAt,
                                     @Param("beforeId") UUID beforeId,
                                     Pageable pageable);

    @Query("""
            select e from DeviceEvent e where e.keyBoxId = :keyBoxId and e.type in :types
            order by e.occurredAt desc, e.id desc
            """)
    List<DeviceEvent> findAlerts(@Param("keyBoxId") UUID keyBoxId,
                                 @Param("types") Collection<EventType> types,
                                 Pageable pageable);

    @Query("""
            select e from DeviceEvent e where e.keyBoxId = :keyBoxId and e.type in :types
              and (e.occurredAt < :beforeAt or (e.occurredAt = :beforeAt and e.id < :beforeId))
            order by e.occurredAt desc, e.id desc
            """)
    List<DeviceEvent> findAlertsBefore(@Param("keyBoxId") UUID keyBoxId,
                                       @Param("types") Collection<EventType> types,
                                       @Param("beforeAt") Instant beforeAt,
                                       @Param("beforeId") UUID beforeId,
                                       Pageable pageable);
}
