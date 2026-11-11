package com.smartkey.pricing.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SeasonRepository extends JpaRepository<Season, UUID> {

    List<Season> findByCabinIdOrderByStartDateAsc(UUID cabinId);

    Optional<Season> findByIdAndCabinId(UUID id, UUID cabinId);
}
