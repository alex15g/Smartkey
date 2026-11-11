package com.smartkey.cabin.domain;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface CabinRepository extends JpaRepository<Cabin, UUID> {

    // select ... for update, serializes bookings on the same cabin
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cabin c where c.id = :id")
    Optional<Cabin> findByIdForUpdate(@Param("id") UUID id);
}
