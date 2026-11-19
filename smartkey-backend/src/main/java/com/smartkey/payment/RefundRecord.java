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
@Table(name = "reservation_refunds")
public class RefundRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Column(name = "recorded_by", nullable = false, updatable = false)
    private UUID recordedBy;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfflinePaymentMethod method;

    @Column(name = "refunded_at", nullable = false)
    private Instant refundedAt;

    @Column(length = 500)
    private String note;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected RefundRecord() { }

    public RefundRecord(UUID reservationId, UUID recordedBy, BigDecimal amount, OfflinePaymentMethod method,
                        Instant refundedAt, String note) {
        this.reservationId = reservationId;
        this.recordedBy = recordedBy;
        this.amount = amount;
        this.method = method;
        this.refundedAt = refundedAt;
        this.note = note;
    }

    public UUID getId() { return id; }
    public UUID getReservationId() { return reservationId; }
    public BigDecimal getAmount() { return amount; }
    public OfflinePaymentMethod getMethod() { return method; }
    public Instant getRefundedAt() { return refundedAt; }
    public String getNote() { return note; }
}
