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

    boolean existsByCabinIdAndArrivalCodeHmacAndRevokedAtIsNull(UUID cabinId, String codeHmac);

    boolean existsByCabinIdAndDepartureCodeHmacAndRevokedAtIsNull(UUID cabinId, String codeHmac);

    @Query("""
            select c from AccessCode c
            where c.cabinId = :cabinId and c.revokedAt is null
              and ((c.arrivalCodeHmac = :hmac and c.arrivalConsumedAt is null)
                or (c.departureCodeHmac = :hmac and c.departureConsumedAt is null))
            """)
    Optional<AccessCode> findActiveByCabinIdAndHmac(@Param("cabinId") UUID cabinId,
                                                    @Param("hmac") String hmac);

    //locked row: two scans with the same code can not both win
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from AccessCode c
            where c.cabinId = :cabinId and c.revokedAt is null
              and ((c.arrivalCodeHmac = :hmac and c.arrivalConsumedAt is null)
                or (c.departureCodeHmac = :hmac and c.departureConsumedAt is null))
            """)
    Optional<AccessCode> findActiveByCabinIdAndHmacForUpdate(@Param("cabinId") UUID cabinId,
                                                             @Param("hmac") String hmac);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AccessCode c where c.id = :id")
    Optional<AccessCode> findByIdForUpdate(@Param("id") UUID id);

    Optional<AccessCode> findFirstByReservationIdAndRevokedAtIsNullOrderByCreatedAtDesc(UUID reservationId);

    @Modifying
    @Query("""
            update AccessCode c set c.revokedAt = :now
            where c.reservationId = :reservationId and c.revokedAt is null
            """)
    int revokeActiveForReservation(@Param("reservationId") UUID reservationId, @Param("now") Instant now);
}
