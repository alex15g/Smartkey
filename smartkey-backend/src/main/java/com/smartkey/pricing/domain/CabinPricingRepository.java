package com.smartkey.pricing.domain;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CabinPricingRepository extends JpaRepository<CabinPricing, UUID> {
}
