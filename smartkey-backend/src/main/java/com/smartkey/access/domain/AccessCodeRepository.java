package com.smartkey.access.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface AccessCodeRepository extends JpaRepository<AccessCode, UUID> {

    boolean existsByCabinIdAndCodeHmacAndDepartureConsumedAtIsNullAndRevokedAtIsNull(UUID cabinId, String codeHmac);

    //locked row: two scans with the same code can not both win
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from AccessCode c
            where c.cabinId = :cabinId and c.codeHmac = :hmac and c.revokedAt is null
              and ((c.arrivalConsumedAt is null and c.arrivalFrom <= :now and c.arrivalUntil > :now)
                or (c.departureConsumedAt is null and c.departureFrom <= :now and c.departureUntil > :now))
            """)
    Optional<AccessCode> findUsableForUpdate(@Param("cabinId") UUID cabinId,
                                             @Param("hmac") String hmac,
                                             @Param("now") Instant now);

    @Modifying
    @Query("""
            update AccessCode c set c.revokedAt = :now
            where c.reservationId = :reservationId and c.departureConsumedAt is null and c.revokedAt is null
            """)
    int revokeActiveForReservation(@Param("reservationId") UUID reservationId, @Param("now") Instant now);
}
