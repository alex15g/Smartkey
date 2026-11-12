package com.smartkey.reservation.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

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

    //the latest stay that waits for its key
    Optional<Reservation> findFirstByCabinIdAndStatusInOrderByCheckInAtDesc(UUID cabinId,
                                                                           Collection<ReservationStatus> statuses);

    List<Reservation> findByStatusAndCheckOutAtBefore(ReservationStatus status, Instant before);

    @Query(value = """
            select r.* from reservations r
            join cabins c on c.id = r.cabin_id
            join properties p on p.id = c.property_id
            where r.id = :reservationId and p.owner_id = :ownerId
            """, nativeQuery = true)
    Optional<Reservation> findOwnedById(@Param("reservationId") UUID reservationId,
                                        @Param("ownerId") UUID ownerId);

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
