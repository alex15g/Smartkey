package com.smartkey.pricing.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CabinExtraRepository extends JpaRepository<CabinExtra, UUID> {

    List<CabinExtra> findByPropertyIdOrderByNameAscIdAsc(UUID propertyId);

    Optional<CabinExtra> findByIdAndPropertyId(UUID id, UUID propertyId);

    //active extras the guest can pick for this cabin: the whole property or only this cabin
    @Query("select e from CabinExtra e where e.propertyId = :propertyId and e.active = true "
            + "and (e.cabinId is null or e.cabinId = :cabinId) order by e.name, e.id")
    List<CabinExtra> findAvailable(@Param("propertyId") UUID propertyId, @Param("cabinId") UUID cabinId);

    @Query("select e from CabinExtra e where e.id in :ids and e.propertyId = :propertyId and e.active = true "
            + "and (e.cabinId is null or e.cabinId = :cabinId) order by e.name, e.id")
    List<CabinExtra> findAvailableByIds(@Param("ids") Collection<UUID> ids, @Param("propertyId") UUID propertyId,
                                        @Param("cabinId") UUID cabinId);
}
