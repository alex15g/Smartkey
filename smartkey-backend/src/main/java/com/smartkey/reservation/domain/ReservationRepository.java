package com.smartkey.reservation.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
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
}
