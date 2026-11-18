package com.smartkey.cabin.domain;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface CabinRepository extends JpaRepository<Cabin, UUID> {

    // select ... for update, serializes bookings on the same cabin
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cabin c where c.id = :id")
    Optional<Cabin> findByIdForUpdate(@Param("id") UUID id);

    @EntityGraph(attributePaths = "facilities")
    @Query("select c from Cabin c where c.property.owner.id = :ownerId order by c.createdAt desc")
    List<Cabin> findAllByPropertyOwnerIdOrderByCreatedAtDesc(@Param("ownerId") UUID ownerId);

    @EntityGraph(attributePaths = "facilities")
    @Query("select c from Cabin c where c.id = :cabinId and c.property.owner.id = :ownerId")
    Optional<Cabin> findByIdAndPropertyOwnerId(@Param("cabinId") UUID cabinId,
                                                @Param("ownerId") UUID ownerId);

    @Query("select c from Cabin c where c.id = :cabinId and c.active = true "
            + "and c.property.publicVisible = true and c.property.slug = :slug")
    Optional<Cabin> findPublicByIdAndPropertySlug(@Param("cabinId") UUID cabinId, @Param("slug") String slug);

    @Query("select c from Cabin c where c.id = :cabinId and c.active = true "
            + "and c.property.publicVisible = true")
    Optional<Cabin> findPublicById(@Param("cabinId") UUID cabinId);

    @Query("select c from Cabin c where c.active = true and c.property.publicVisible = true "
            + "and c.property.slug = :slug and c.capacity >= :guests order by c.createdAt desc")
    List<Cabin> findPublicByPropertySlugAndCapacity(@Param("slug") String slug, @Param("guests") int guests);

    @Query("select c from Cabin c where c.active = true and c.property.publicVisible = true "
            + "and c.property.slug = :slug order by c.createdAt desc")
    List<Cabin> findPublicByPropertySlug(@Param("slug") String slug);

    @Query("select c from Cabin c where c.active = true and c.featured = true "
            + "and c.property.publicVisible = true and c.property.slug = :slug order by c.createdAt desc")
    List<Cabin> findFeaturedPublicByPropertySlug(@Param("slug") String slug);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cabin c where c.id = :cabinId and c.property.owner.id = :ownerId")
    Optional<Cabin> findOwnedByIdForUpdate(@Param("cabinId") UUID cabinId, @Param("ownerId") UUID ownerId);
}
