package com.smartkey.pricing.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {

    List<Coupon> findByPropertyIdOrderByCodeAsc(UUID propertyId);

    Optional<Coupon> findByIdAndPropertyId(UUID id, UUID propertyId);

    Optional<Coupon> findByPropertyIdAndCode(UUID propertyId, String code);

    //one statement checks the rules again and counts the use, so two bookings cannot take the last use
    @Modifying
    @Query("update Coupon c set c.usedCount = c.usedCount + 1 where c.id = :id and c.active = true "
            + "and (c.maxUses is null or c.usedCount < c.maxUses) "
            + "and (c.validFrom is null or c.validFrom <= :today) and (c.validTo is null or c.validTo >= :today)")
    int redeem(@Param("id") UUID id, @Param("today") LocalDate today);
}
