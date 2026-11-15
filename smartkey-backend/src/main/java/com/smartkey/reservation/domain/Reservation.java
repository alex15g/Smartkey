package com.smartkey.reservation.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.smartkey.shared.error.BusinessRuleException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "reservations")
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "cabin_id", nullable = false, updatable = false)
    private UUID cabinId;

    @Column(name = "guest_name", nullable = false, length = 160)
    private String guestName;

    @Column(name = "guest_email", nullable = false, length = 254)
    private String guestEmail;

    @Column(name = "guest_count", nullable = false)
    private int guestCount;

    @Column(name = "check_in_at", nullable = false)
    private Instant checkInAt;

    @Column(name = "check_out_at", nullable = false)
    private Instant checkOutAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationSource source;

    @Version
    private long version;

    @Column(name = "total_price", precision = 10, scale = 2)
    private BigDecimal totalPrice;

    @Column(name = "price_currency", length = 3)
    private String priceCurrency;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Reservation() {
        // for jpa
    }

    private Reservation(UUID cabinId, String guestName, String guestEmail, int guestCount,
                        StayPeriod stay, ReservationSource source, ReservationStatus status, Instant createdAt) {
        this.cabinId = cabinId;
        this.guestName = guestName;
        this.guestEmail = guestEmail;
        this.guestCount = guestCount;
        this.checkInAt = stay.checkIn();
        this.checkOutAt = stay.checkOut();
        this.source = source;
        this.status = status;
        this.createdAt = createdAt;
    }

    public static Reservation create(UUID cabinId, String guestName, String guestEmail, int guestCount,
                                     StayPeriod stay, ReservationSource source, Instant now) {
        // requests from the public site wait for the owner, the rest are confirmed
        ReservationStatus initial = source == ReservationSource.DIRECT
                ? ReservationStatus.PENDING
                : ReservationStatus.CONFIRMED;
        return new Reservation(cabinId, guestName, guestEmail, guestCount, stay, source, initial, now);
    }

    public void confirm() {
        moveTo(ReservationStatus.CONFIRMED);
    }

    public void updateDetails(String guestName, String guestEmail, int guestCount, StayPeriod stay) {
        if (status != ReservationStatus.PENDING && status != ReservationStatus.CONFIRMED) {
            throw new BusinessRuleException("only pending or confirmed reservations can be changed");
        }
        this.guestName = guestName;
        this.guestEmail = guestEmail;
        this.guestCount = guestCount;
        this.checkInAt = stay.checkIn();
        this.checkOutAt = stay.checkOut();
    }

    public void cancel() {
        moveTo(ReservationStatus.CANCELLED);
    }

    //the guest took the key from the box
    public void markCheckedIn() {
        moveTo(ReservationStatus.CHECKED_IN);
    }

    //the key is back in the box
    public void markCheckedOut() {
        moveTo(ReservationStatus.CHECKED_OUT);
    }

    //the stay is over but the key was not returned
    public void markOverdue() {
        moveTo(ReservationStatus.OVERDUE);
    }

    private void moveTo(ReservationStatus next) {
        if (!status.canMoveTo(next)) {
            throw new BusinessRuleException("cannot move reservation from " + status + " to " + next);
        }
        this.status = next;
    }

    public StayPeriod stay() {
        return new StayPeriod(checkInAt, checkOutAt);
    }

    //price snapshot, later tariff changes do not touch old reservations
    public void applyPrice(BigDecimal total, String currency) {
        this.totalPrice = total;
        this.priceCurrency = currency;
    }

    public BigDecimal getTotalPrice() {
        return totalPrice;
    }

    public String getPriceCurrency() {
        return priceCurrency;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCabinId() {
        return cabinId;
    }

    public String getGuestName() {
        return guestName;
    }

    public String getGuestEmail() {
        return guestEmail;
    }

    public int getGuestCount() {
        return guestCount;
    }

    public Instant getCheckInAt() {
        return checkInAt;
    }

    public Instant getCheckOutAt() {
        return checkOutAt;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public ReservationSource getSource() {
        return source;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public long getVersion() {
        return version;
    }
}
