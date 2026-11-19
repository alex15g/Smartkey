package com.smartkey.payment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.owner.OwnerAuditService;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.service.ReservationPriceChangedEvent;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class PaymentService {

    private final ReservationRepository reservations;
    private final PaymentRecordRepository payments;
    private final JdbcTemplate jdbc;
    private final OwnerAuditService audit;
    private final ApplicationEventPublisher events;

    public PaymentService(ReservationRepository reservations, PaymentRecordRepository payments, JdbcTemplate jdbc,
                          OwnerAuditService audit, ApplicationEventPublisher events) {
        this.events = events;
        this.reservations = reservations;
        this.payments = payments;
        this.jdbc = jdbc;
        this.audit = audit;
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
        reservation.updatePaymentStatus(statusFor(next, reservation.getDepositAmount(), reservation.getTotalPrice()));
        return PaymentView.from(saved);
    }

    @Transactional
    public Reservation updateTerms(UUID ownerId, UUID reservationId, PaymentTermsRequest request) {
        Reservation reservation = reservations.findOwnedByIdForUpdate(reservationId, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        if (reservation.getStatus() == ReservationStatus.REJECTED) {
            throw new BusinessRuleException("a rejected reservation cannot have payment terms");
        }
        //a zero deposit means no deposit
        BigDecimal deposit = request.depositAmount() == null || request.depositAmount().signum() == 0
                ? null : request.depositAmount();
        BigDecimal total = reservation.getTotalPrice();
        if (deposit != null && total == null) {
            throw new BusinessRuleException("a reservation without a price cannot have a deposit");
        }
        if (deposit != null && deposit.compareTo(total) > 0) {
            throw new BusinessRuleException("the deposit is greater than the total price");
        }
        if (request.depositDueAt() != null && request.balanceDueAt() != null
                && request.balanceDueAt().isBefore(request.depositDueAt())) {
            throw new BusinessRuleException("the balance due date is before the deposit due date");
        }
        reservation.updatePaymentTerms(deposit, request.depositDueAt(), request.balanceDueAt());
        //a changed deposit can move the status between partial and deposit paid
        if (total != null) {
            reservation.updatePaymentStatus(statusFor(paidTotal(reservationId), deposit, total));
        }
        return reservation;
    }

    @Transactional
    public Reservation changePrice(UUID ownerId, UUID reservationId, ReservationPriceRequest request) {
        Reservation reservation = reservations.findOwnedByIdForUpdate(reservationId, ownerId)
                .orElseThrow(() -> new NotFoundException("reservation not found"));
        if (reservation.getStatus() == ReservationStatus.REJECTED) {
            throw new BusinessRuleException("a rejected reservation cannot have its price changed");
        }
        String existing = reservation.getPriceCurrency();
        if (existing == null && request.currency() == null) {
            throw new BusinessRuleException("the currency is required for a reservation without a price");
        }
        if (existing != null && request.currency() != null && !existing.equals(request.currency())) {
            throw new BusinessRuleException("the currency of a reservation cannot be changed");
        }
        boolean changed = applyTotal(ownerId, reservation, request.totalPrice(),
                existing == null ? request.currency() : existing, true);
        if (changed) {
            //listeners read the reservation with sql, so the new price must be written first
            reservations.flush();
            events.publishEvent(new ReservationPriceChangedEvent(reservationId));
        }
        return reservation;
    }

    //one place for the price rules: the total never goes below the paid amount or the deposit
    //returns true when the total or the currency changed
    @Transactional
    public boolean applyTotal(UUID ownerId, Reservation reservation, BigDecimal total, String currency,
                              boolean manual) {
        BigDecimal paid = paidTotal(reservation.getId());
        BigDecimal deposit = reservation.getDepositAmount();
        if (total == null && (paid.signum() > 0 || deposit != null)) {
            throw new BusinessRuleException("the price cannot be removed while a deposit or payments exist");
        }
        if (total != null && total.compareTo(paid) < 0) {
            throw new BusinessRuleException("the new price is below the amount already paid");
        }
        if (total != null && deposit != null && total.compareTo(deposit) < 0) {
            throw new BusinessRuleException("the deposit is greater than the new price");
        }
        BigDecimal oldTotal = reservation.getTotalPrice();
        String oldCurrency = reservation.getPriceCurrency();
        if (manual) {
            reservation.applyManualPrice(total, currency);
        } else {
            reservation.applyPrice(total, currency);
        }
        reservation.updatePaymentStatus(total == null ? "NOT_RECORDED" : statusFor(paid, deposit, total));
        boolean sameTotal = oldTotal == null ? total == null : total != null && oldTotal.compareTo(total) == 0;
        boolean changed = !sameTotal || !Objects.equals(oldCurrency, currency);
        if (changed) {
            audit.record(ownerId, "RESERVATION_PRICE_CHANGED", "RESERVATION", reservation.getId(),
                    "price=" + describe(oldTotal, oldCurrency) + " -> " + describe(total, currency)
                            + "; paymentStatus=" + reservation.getPublicPaymentStatus()
                            + "; source=" + (manual ? "MANUAL" : "AUTOMATIC"));
        }
        return changed;
    }

    private static String describe(BigDecimal total, String currency) {
        return total == null ? "none" : total.toPlainString() + " " + currency;
    }

    static String statusFor(BigDecimal paid, BigDecimal deposit, BigDecimal total) {
        if (paid.signum() == 0) {
            return "NOT_RECORDED";
        }
        if (paid.compareTo(total) >= 0) {
            return "PAID";
        }
        if (deposit != null && deposit.signum() > 0 && paid.compareTo(deposit) >= 0) {
            return "DEPOSIT_PAID";
        }
        return "PARTIAL";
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
