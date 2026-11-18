package com.smartkey.property.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.smartkey.reservation.domain.OfflinePaymentMethod;

public interface PropertyPaymentOptionRepository extends JpaRepository<PropertyPaymentOption, UUID> {

    List<PropertyPaymentOption> findAllByPropertyIdOrderByMethod(UUID propertyId);

    Optional<PropertyPaymentOption> findByPropertyIdAndMethod(UUID propertyId, OfflinePaymentMethod method);
}
