package com.smartkey.access.domain;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AccessAttemptRepository extends JpaRepository<AccessAttempt, UUID> {

    long countByCabinIdAndOutcomeAndAttemptedAtAfter(UUID cabinId, AccessOutcome outcome, Instant since);
}
