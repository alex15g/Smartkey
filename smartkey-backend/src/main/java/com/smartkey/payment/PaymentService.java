package com.smartkey.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class PaymentService {

    private final ReservationRepository reservations;
    private final PaymentRecordRepository payments;
    private final JdbcTemplate jdbc;

    public PaymentService(ReservationRepository reservations, PaymentRecordRepository payments, JdbcTemplate jdbc) {
        this.reservations = reservations;
        this.payments = payments;
        this.jdbc = jdbc;
    }

    @Transactional
    public PaymentView record(UUID ownerId, UUID reservationId, PaymentRequest request) {
        Reservation reservation = reservations.findOwnedByIdForUpdate(reservationId, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        //a rejected request never became a stay, money for it is a refund and not a payment
        if (reservation.getStatus() == ReservationStatus.REJECTED) {
            throw new BusinessRuleException("a rejected reservation cannot accept a payment record");
        }
        if (reservation.getTotalPrice() == null) {
            throw new BusinessRuleException("a reservation without a price cannot accept a payment record");
        }
        BigDecimal previous = paidTotal(reservationId);
        BigDecimal next = previous.add(request.amount());
        if (next.compareTo(reservation.getTotalPrice()) > 0) {
            throw new BusinessRuleException("the payment is greater than the remaining balance");
        }
        PaymentRecord saved = payments.save(new PaymentRecord(reservationId, ownerId, request.amount(),
                request.method(), request.receivedAt(), request.note() == null ? null : request.note().trim()));
        reservation.updatePaymentStatus(next.compareTo(reservation.getTotalPrice()) == 0 ? "PAID" : "PARTIAL");
        return PaymentView.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PaymentView> list(UUID ownerId, UUID reservationId) {
        if (!reservations.existsByIdAndOwnerId(reservationId, ownerId)) {
            throw new NotFoundException("reservation not found");
        }
        return payments.findAllByReservationIdOrderByReceivedAtDesc(reservationId).stream()
                .map(PaymentView::from).toList();
    }

    private BigDecimal paidTotal(UUID reservationId) {
        BigDecimal amount = jdbc.queryForObject("select coalesce(sum(amount), 0) from reservation_payments "
                + "where reservation_id = ?", BigDecimal.class, reservationId);
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
