package com.smartkey.pricing.domain;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReservationExtraRepository extends JpaRepository<ReservationExtra, UUID> {

    List<ReservationExtra> findByReservationIdOrderByNameAscIdAsc(UUID reservationId);

    boolean existsByReservationId(UUID reservationId);
}
