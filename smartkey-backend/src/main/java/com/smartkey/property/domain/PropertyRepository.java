package com.smartkey.property.domain;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PropertyRepository extends JpaRepository<Property, UUID> {

    Optional<Property> findFirstByOwnerIdOrderByCreatedAtAsc(UUID ownerId);

    Optional<Property> findBySlugAndPublicVisibleTrue(String slug);

    Optional<Property> findByOwnerId(UUID ownerId);

    boolean existsBySlugAndIdNot(String slug, UUID id);
}
