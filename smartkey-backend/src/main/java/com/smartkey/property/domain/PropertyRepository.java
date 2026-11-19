package com.smartkey.property.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PropertyRepository extends JpaRepository<Property, UUID> {

    Optional<Property> findFirstByOwnerIdOrderByCreatedAtAsc(UUID ownerId);

    Optional<Property> findBySlugAndPublicVisibleTrue(String slug);

    Optional<Property> findByOwnerId(UUID ownerId);

    List<Property> findAllByPublicVisibleTrueOrderBySlugAsc();

    boolean existsBySlugAndIdNot(String slug, UUID id);
}
