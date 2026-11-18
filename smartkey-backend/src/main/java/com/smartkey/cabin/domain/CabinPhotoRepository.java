package com.smartkey.cabin.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CabinPhotoRepository extends JpaRepository<CabinPhoto, UUID> {

    List<CabinPhoto> findAllByCabinIdOrderBySortOrderAsc(UUID cabinId);

    long countByCabinId(UUID cabinId);

    Optional<CabinPhoto> findByIdAndCabinId(UUID id, UUID cabinId);
}
