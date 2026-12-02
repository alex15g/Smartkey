package com.smartkey.access.domain;

import java.time.Instant;
import java.util.UUID;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccessAttemptRepository extends JpaRepository<AccessAttempt, UUID> {

    //newest first, the page size is how many moments are needed
    @Query("""
            select a.attemptedAt from AccessAttempt a where a.cabinId = :cabinId and a.outcome = :outcome
            order by a.attemptedAt desc
            """)
    List<Instant> findLatestAttemptTimes(@Param("cabinId") UUID cabinId, @Param("outcome") AccessOutcome outcome,
                                         Pageable page);
}
