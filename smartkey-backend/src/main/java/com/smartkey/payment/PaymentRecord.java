package com.smartkey.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.smartkey.reservation.domain.OfflinePaymentMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "reservation_payments")
public class PaymentRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Column(name = "received_by", nullable = false, updatable = false)
    private UUID receivedBy;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfflinePaymentMethod method;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(length = 500)
    private String note;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected PaymentRecord() { }

    public PaymentRecord(UUID reservationId, UUID receivedBy, BigDecimal amount, OfflinePaymentMethod method,
                         Instant receivedAt, String note) {
        this.reservationId = reservationId;
        this.receivedBy = receivedBy;
        this.amount = amount;
        this.method = method;
        this.receivedAt = receivedAt;
        this.note = note;
    }

    public UUID getId() { return id; }
    public UUID getReservationId() { return reservationId; }
    public BigDecimal getAmount() { return amount; }
    public OfflinePaymentMethod getMethod() { return method; }
    public Instant getReceivedAt() { return receivedAt; }
    public String getNote() { return note; }
}
