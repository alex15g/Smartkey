package com.smartkey.payment;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRecordRepository extends JpaRepository<RefundRecord, UUID> {

    List<RefundRecord> findAllByReservationIdOrderByRefundedAtDesc(UUID reservationId);
}
