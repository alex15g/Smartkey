package com.smartkey.reservation.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = """
            select r.* from reservations r
            join cabins c on c.id = r.cabin_id
            join properties p on p.id = c.property_id
            where r.id = :reservationId and p.owner_id = :ownerId
            for update of r
            """, nativeQuery = true)
    Optional<Reservation> findOwnedByIdForUpdate(@Param("reservationId") UUID reservationId,
                                                 @Param("ownerId") UUID ownerId);

    @Query(value = """
            select r.cabin_id from reservations r
            join cabins c on c.id = r.cabin_id
            join properties p on p.id = c.property_id
            where r.id = :reservationId and p.owner_id = :ownerId
            """, nativeQuery = true)
    Optional<UUID> findCabinIdByOwnedReservation(@Param("reservationId") UUID reservationId,
                                                 @Param("ownerId") UUID ownerId);

    //finished reservations whose guest data passed the retention period, oldest first
    @Query(value = """
            select r.id from reservations r
            where r.anonymized_at is null
              and r.status in ('CHECKED_OUT', 'CANCELLED', 'REJECTED', 'NO_SHOW')
              and r.check_out_at < :threshold
            order by r.check_out_at
            limit :batchSize
            """, nativeQuery = true)
    List<UUID> findDueForAnonymization(@Param("threshold") Instant threshold, @Param("batchSize") int batchSize);

    @Query(value = """
            select p.owner_id from reservations r
            join cabins c on c.id = r.cabin_id
            join properties p on p.id = c.property_id
            where r.id = :reservationId
            """, nativeQuery = true)
    Optional<UUID> findOwnerIdByReservation(@Param("reservationId") UUID reservationId);

    @Query("""
            select count(r) from Reservation r
            where r.cabinId = :cabinId
              and r.status in :statuses
              and r.checkInAt < :checkOut
              and r.checkOutAt > :checkIn
            """)
    long countOverlapping(@Param("cabinId") UUID cabinId,
                          @Param("checkIn") Instant checkIn,
                          @Param("checkOut") Instant checkOut,
                          @Param("statuses") Collection<ReservationStatus> statuses);

    @Query("""
            select count(r) from Reservation r
            where r.cabinId = :cabinId and r.id <> :reservationId
              and r.status in :statuses
              and r.checkInAt < :checkOut and r.checkOutAt > :checkIn
            """)
    long countOverlappingExcept(@Param("cabinId") UUID cabinId, @Param("reservationId") UUID reservationId,
                                @Param("checkIn") Instant checkIn, @Param("checkOut") Instant checkOut,
                                @Param("statuses") Collection<ReservationStatus> statuses);

    @Query("""
            select r from Reservation r
            where r.cabinId = :cabinId
              and r.checkInAt < :to
              and r.checkOutAt > :from
            order by r.checkInAt
            """)
    List<Reservation> findInRange(@Param("cabinId") UUID cabinId,
                                  @Param("from") Instant from,
                                  @Param("to") Instant to);

    //the stay that is running at the moment the key left the box, dates never overlap so there is at most one
    @Query("""
            select r from Reservation r
            where r.cabinId = :cabinId
              and r.status = com.smartkey.reservation.domain.ReservationStatus.CONFIRMED
              and r.checkInAt <= :at
              and r.checkOutAt > :at
            """)
    Optional<Reservation> findCheckInCandidate(@Param("cabinId") UUID cabinId, @Param("at") Instant at);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select r from Reservation r
            where r.cabinId = :cabinId
              and r.status = com.smartkey.reservation.domain.ReservationStatus.CONFIRMED
              and r.checkInAt <= :at
              and r.checkOutAt > :at
            """)
    Optional<Reservation> findCheckInCandidateForUpdate(@Param("cabinId") UUID cabinId,
                                                        @Param("at") Instant at);

    //the latest stay that waits for its key
    Optional<Reservation> findFirstByCabinIdAndStatusInOrderByCheckInAtDesc(UUID cabinId,
                                                                           Collection<ReservationStatus> statuses);

    @Query(value = """
            select * from reservations
            where cabin_id = :cabinId and status in (:statuses)
            order by check_in_at desc
            limit 1
            for update
            """, nativeQuery = true)
    Optional<Reservation> findLatestWaitingForKeyForUpdate(@Param("cabinId") UUID cabinId,
                                                           @Param("statuses") Collection<String> statuses);

    List<Reservation> findByStatusAndCheckOutAtBefore(ReservationStatus status, Instant before);

    @Query(value = """
            select * from reservations
            where status = 'CHECKED_IN' and check_out_at <= :before
            order by check_out_at
            for update skip locked
            """, nativeQuery = true)
    List<Reservation> lockOverdueBefore(@Param("before") Instant before);

    //confirmed stays whose window is over and that never got a check-in
    @Query(value = """
            select * from reservations
            where status = 'CONFIRMED' and check_out_at <= :before
            order by check_out_at
            for update skip locked
            """, nativeQuery = true)
    List<Reservation> lockNoShowBefore(@Param("before") Instant before);

    @Query(value = """
            select r.* from reservations r
            join cabins c on c.id = r.cabin_id
            join properties p on p.id = c.property_id
            where r.id = :reservationId and p.owner_id = :ownerId
            """, nativeQuery = true)
    Optional<Reservation> findOwnedById(@Param("reservationId") UUID reservationId,
                                        @Param("ownerId") UUID ownerId);

    @Query(value = "select exists (select 1 from reservations r join cabins c on c.id = r.cabin_id "
            + "join properties p on p.id = c.property_id where r.id = :reservationId and p.owner_id = :ownerId)",
            nativeQuery = true)
    boolean existsByIdAndOwnerId(@Param("reservationId") UUID reservationId, @Param("ownerId") UUID ownerId);

    @Query(value = """
            select r.* from reservations r
            join cabins c on c.id = r.cabin_id
            join properties p on p.id = c.property_id
            where c.id = :cabinId and p.owner_id = :ownerId
              and r.check_in_at < :to and r.check_out_at > :from
            order by r.check_in_at
            """, nativeQuery = true)
    List<Reservation> findOwnedInRange(@Param("cabinId") UUID cabinId,
                                       @Param("ownerId") UUID ownerId,
                                       @Param("from") Instant from,
                                       @Param("to") Instant to);
}
