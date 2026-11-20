package com.smartkey.device.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DeviceCommandRepository extends JpaRepository<DeviceCommand, UUID> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from DeviceCommand c where c.id = :id")
    java.util.Optional<DeviceCommand> findByIdForUpdate(@Param("id") UUID id);

    //skip locked: two servers never take the same command
    @Query(value = """
            select * from device_commands
            where status = 'PENDING'
            order by created_at
            limit :limit
            for update skip locked
            """, nativeQuery = true)
    List<DeviceCommand> lockPending(@Param("limit") int limit);

    @Query(value = """
            select * from device_commands
            where status = 'SENT' and last_publish_attempt_at < :before
            order by created_at
            limit :limit
            for update skip locked
            """, nativeQuery = true)
    List<DeviceCommand> lockSentBefore(@Param("before") Instant before, @Param("limit") int limit);

    //was the door allowed to open: an unlock that left the server not long before the event
    @Query("""
            select count(c) from DeviceCommand c
            where c.keyBoxId = :keyBoxId and c.slotNumber = :slotNumber
              and c.type = com.smartkey.device.domain.CommandType.UNLOCK
              and c.status in (com.smartkey.device.domain.CommandStatus.SENT,
                               com.smartkey.device.domain.CommandStatus.ACKED)
              and c.lastPublishAttemptAt > :since
            """)
    long countRecentUnlocks(@Param("keyBoxId") UUID keyBoxId,
                               @Param("slotNumber") int slotNumber,
                               @Param("since") Instant since);

    //an unlock that is still waiting to be sent or to be acknowledged
    boolean existsByKeyBoxIdAndSlotNumberAndTypeAndStatusIn(UUID keyBoxId, Integer slotNumber, CommandType type,
                                                            Collection<CommandStatus> statuses);

    //code syncs that are still waiting to be sent or acknowledged
    List<DeviceCommand> findByKeyBoxIdAndTypeAndStatusIn(UUID keyBoxId, CommandType type,
                                                         Collection<CommandStatus> statuses);

    List<DeviceCommand> findByKeyBoxIdOrderByCreatedAtDesc(UUID keyBoxId, Pageable pageable);

    @Modifying
    @Query("delete from DeviceCommand c where c.status in :statuses and c.createdAt < :before")
    int deleteByStatusInAndCreatedAtBefore(@Param("statuses") Collection<CommandStatus> statuses,
                                           @Param("before") Instant before);
}
