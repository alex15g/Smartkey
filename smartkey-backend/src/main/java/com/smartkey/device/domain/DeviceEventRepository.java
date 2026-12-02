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

    boolean existsByKeyBoxIdAndSlotNumberAndTypeAndOccurredAtGreaterThanEqual(
            UUID keyBoxId, Integer slotNumber, EventType type, Instant occurredAt);

    //the last valid mode change at or before a moment tells the mode the box had then
    @Query("""
            select e from DeviceEvent e where e.keyBoxId = :keyBoxId
              and e.type = com.smartkey.device.domain.EventType.MODE_CHANGED and e.detail is not null
              and e.occurredAt <= :at
            order by e.occurredAt desc, e.receivedAt desc
            """)
    List<DeviceEvent> findModeChangesUpTo(@Param("keyBoxId") UUID keyBoxId, @Param("at") Instant at,
                                          Pageable pageable);

    //offline code reports of a slot in a time range that no door opening uses yet
    @Query("""
            select c from DeviceEvent c where c.keyBoxId = :keyBoxId and c.slotNumber = :slot
              and c.type = com.smartkey.device.domain.EventType.OFFLINE_CODE_USED
              and c.occurredAt >= :from and c.occurredAt <= :to
              and not exists (select d.id from DeviceEvent d where d.matchedEventId = c.id)
            order by c.occurredAt asc, c.receivedAt asc
            """)
    List<DeviceEvent> findFreeOfflineCodeReports(@Param("keyBoxId") UUID keyBoxId, @Param("slot") Integer slot,
                                                 @Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select d from DeviceEvent d where d.keyBoxId = :keyBoxId and d.slotNumber = :slot
              and d.offlineCheck = com.smartkey.device.domain.OfflineCheck.PENDING
              and d.occurredAt >= :from and d.occurredAt <= :to
            order by d.occurredAt asc, d.receivedAt asc
            """)
    List<DeviceEvent> findPendingDoorOpenings(@Param("keyBoxId") UUID keyBoxId, @Param("slot") Integer slot,
                                              @Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select d from DeviceEvent d where d.keyBoxId = :keyBoxId
              and d.offlineCheck = com.smartkey.device.domain.OfflineCheck.PENDING and d.occurredAt <= :until
            order by d.occurredAt asc, d.receivedAt asc
            """)
    List<DeviceEvent> findPendingDoorOpeningsUntil(@Param("keyBoxId") UUID keyBoxId, @Param("until") Instant until);

    @Query("""
            select d from DeviceEvent d where d.keyBoxId = :keyBoxId
              and d.offlineCheck = com.smartkey.device.domain.OfflineCheck.PENDING and d.receivedAt <= :cutoff
            order by d.occurredAt asc, d.receivedAt asc
            """)
    List<DeviceEvent> findPendingDoorOpeningsReceivedBefore(@Param("keyBoxId") UUID keyBoxId,
                                                            @Param("cutoff") Instant cutoff);

    @Query("""
            select distinct d.keyBoxId from DeviceEvent d
            where d.offlineCheck = com.smartkey.device.domain.OfflineCheck.PENDING and d.receivedAt <= :cutoff
            """)
    List<UUID> findBoxesWithPendingDoorOpeningsReceivedBefore(@Param("cutoff") Instant cutoff);

    @Query("""
            select e from DeviceEvent e where e.keyBoxId = :keyBoxId
              and (e.occurredAt, e.id) < (:beforeAt, :beforeId)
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
              and (e.occurredAt, e.id) < (:beforeAt, :beforeId)
            order by e.occurredAt desc, e.id desc
            """)
    List<DeviceEvent> findAlertsBefore(@Param("keyBoxId") UUID keyBoxId,
                                       @Param("types") Collection<EventType> types,
                                       @Param("beforeAt") Instant beforeAt,
                                       @Param("beforeId") UUID beforeId,
                                       Pageable pageable);
}
