package com.smartkey.payment;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRecordRepository extends JpaRepository<PaymentRecord, UUID> {
    List<PaymentRecord> findAllByReservationIdOrderByReceivedAtDesc(UUID reservationId);
}
