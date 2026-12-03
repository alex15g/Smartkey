package com.smartkey.reservation.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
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

    public static final String ANONYMIZED_NAME = "Anonimizat";
    public static final String ANONYMIZED_EMAIL = "anonymized@invalid";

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

    @Column(name = "price_manually_set", nullable = false)
    private boolean priceManuallySet;

    @Column(name = "estimated_arrival_time")
    private LocalTime estimatedArrivalTime;

    @Column(name = "guest_notes", length = 2000)
    private String guestNotes;

    @Column(name = "terms_accepted_at")
    private Instant termsAcceptedAt;

    @Column(name = "accepted_terms_version", length = 80)
    private String acceptedTermsVersion;

    @Column(name = "accepted_terms_snapshot", columnDefinition = "text")
    private String acceptedTermsSnapshot;

    @Column(name = "cancellation_accepted_at")
    private Instant cancellationAcceptedAt;

    @Column(name = "accepted_cancellation_version", length = 80)
    private String acceptedCancellationVersion;

    @Column(name = "accepted_cancellation_snapshot", columnDefinition = "text")
    private String acceptedCancellationSnapshot;

    @Column(name = "accepted_guest_cancellation_enabled")
    private Boolean acceptedGuestCancellationEnabled;

    @Column(name = "accepted_cancellation_deadline_hours")
    private Integer acceptedCancellationDeadlineHours;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20)
    private OfflinePaymentMethod paymentMethod;

    @Column(name = "payment_instructions_snapshot", columnDefinition = "text")
    private String paymentInstructionsSnapshot;

    @Column(name = "payment_status", nullable = false, length = 30)
    private String paymentStatus = "NOT_RECORDED";

    @Column(name = "deposit_amount", precision = 10, scale = 2)
    private BigDecimal depositAmount;

    @Column(name = "deposit_due_at")
    private Instant depositDueAt;

    @Column(name = "balance_due_at")
    private Instant balanceDueAt;

    @Column(name = "cancellation_penalty_amount", precision = 10, scale = 2)
    private BigDecimal cancellationPenaltyAmount;

    @Column(name = "cancellation_penalty_note", length = 500)
    private String cancellationPenaltyNote;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    @Column(name = "owner_note", length = 2000)
    private String ownerNote;

    @Column(name = "privacy_accepted_at")
    private Instant privacyAcceptedAt;

    @Column(name = "privacy_notice_version", length = 80)
    private String privacyNoticeVersion;

    @Column(name = "anonymized_at")
    private Instant anonymizedAt;

    @Column(name = "coupon_id")
    private UUID couponId;

    @Column(name = "coupon_code", length = 40)
    private String couponCode;

    @Column(name = "coupon_discount", precision = 10, scale = 2)
    private BigDecimal couponDiscount;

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

    //an approved early check-in or late check-out moves only the stored times
    public void applyApprovedStayTime(StayPeriod stay) {
        if (status != ReservationStatus.CONFIRMED && status != ReservationStatus.CHECKED_IN) {
            throw new BusinessRuleException("only confirmed or checked in reservations can change the stay time");
        }
        this.checkInAt = stay.checkIn();
        this.checkOutAt = stay.checkOut();
    }

    public void cancel() {
        moveTo(ReservationStatus.CANCELLED);
    }

    public void cancel(String reason) {
        moveTo(ReservationStatus.CANCELLED);
        this.decisionReason = reason;
    }

    public void reject(String reason) {
        moveTo(ReservationStatus.REJECTED);
        this.decisionReason = reason;
    }

    public void updateOwnerNote(String note) {
        this.ownerNote = note;
    }

    public void updatePaymentStatus(String status) {
        this.paymentStatus = status;
    }

    public void updatePaymentTerms(BigDecimal depositAmount, Instant depositDueAt, Instant balanceDueAt) {
        this.depositAmount = depositAmount;
        this.depositDueAt = depositDueAt;
        this.balanceDueAt = balanceDueAt;
    }

    //a null amount clears the penalty
    public void applyCancellationPenalty(BigDecimal amount, String note) {
        this.cancellationPenaltyAmount = amount;
        this.cancellationPenaltyNote = amount == null ? null : note;
    }

    //the deposit is still open while nothing or less than the deposit was paid
    public boolean isDepositOverdue(Instant now) {
        boolean depositOpen = "NOT_RECORDED".equals(paymentStatus) || "PENDING".equals(paymentStatus)
                || "PARTIAL".equals(paymentStatus);
        return isPaymentTracked() && depositOpen && depositAmount != null && depositAmount.signum() > 0
                && depositDueAt != null && depositDueAt.isBefore(now);
    }

    public boolean isBalanceOverdue(Instant now) {
        return isPaymentTracked() && !"PAID".equals(paymentStatus) && balanceDueAt != null
                && balanceDueAt.isBefore(now);
    }

    //cancelled and rejected reservations never show overdue payments
    private boolean isPaymentTracked() {
        return status != ReservationStatus.CANCELLED && status != ReservationStatus.REJECTED;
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

    //the window passed and the guest never took the key
    public void markNoShow() {
        moveTo(ReservationStatus.NO_SHOW);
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

    //the coupon that was used is copied here, so later edits of the coupon do not change the booking
    public void applyCoupon(UUID couponId, String code, BigDecimal discount) {
        this.couponId = couponId;
        this.couponCode = code;
        this.couponDiscount = discount;
    }

    //a price set by the owner is not recomputed when the stay changes
    public void applyManualPrice(BigDecimal total, String currency) {
        applyPrice(total, currency);
        this.priceManuallySet = true;
    }

    public void recordPrivacyConsent(Instant acceptedAt, String noticeVersion) {
        this.privacyAcceptedAt = acceptedAt;
        this.privacyNoticeVersion = noticeVersion;
    }

    //only finished reservations lose their guest data, money and dates stay for the reports
    public void anonymize(Instant now) {
        if (status != ReservationStatus.CHECKED_OUT && status != ReservationStatus.CANCELLED
                && status != ReservationStatus.REJECTED && status != ReservationStatus.NO_SHOW) {
            throw new BusinessRuleException("only finished reservations can be anonymized");
        }
        this.guestName = ANONYMIZED_NAME;
        this.guestEmail = ANONYMIZED_EMAIL;
        this.guestNotes = null;
        this.ownerNote = null;
        this.anonymizedAt = now;
    }

    public void applyPublicBookingDetails(LocalTime estimatedArrivalTime, String guestNotes, Instant acceptedAt,
                                         String termsVersion, String termsSnapshot, String cancellationVersion,
                                         String cancellationSnapshot, boolean guestCancellationEnabled,
                                         int cancellationDeadlineHours, OfflinePaymentMethod paymentMethod,
                                         String paymentInstructionsSnapshot) {
        this.estimatedArrivalTime = estimatedArrivalTime;
        this.guestNotes = guestNotes;
        this.termsAcceptedAt = acceptedAt;
        this.acceptedTermsVersion = termsVersion;
        this.acceptedTermsSnapshot = termsSnapshot;
        this.cancellationAcceptedAt = acceptedAt;
        this.acceptedCancellationVersion = cancellationVersion;
        this.acceptedCancellationSnapshot = cancellationSnapshot;
        this.acceptedGuestCancellationEnabled = guestCancellationEnabled;
        this.acceptedCancellationDeadlineHours = cancellationDeadlineHours;
        this.paymentMethod = paymentMethod;
        this.paymentInstructionsSnapshot = paymentInstructionsSnapshot;
    }

    public String getPublicPaymentStatus() { return paymentStatus; }
    public Instant getPrivacyAcceptedAt() { return privacyAcceptedAt; }
    public String getPrivacyNoticeVersion() { return privacyNoticeVersion; }
    public Instant getAnonymizedAt() { return anonymizedAt; }
    public boolean isAnonymized() { return anonymizedAt != null; }
    public String getCouponCode() { return couponCode; }
    public BigDecimal getCouponDiscount() { return couponDiscount; }
    public boolean hasCoupon() { return couponId != null || couponCode != null; }
    public BigDecimal getDepositAmount() { return depositAmount; }
    public BigDecimal getCancellationPenaltyAmount() { return cancellationPenaltyAmount; }
    public String getCancellationPenaltyNote() { return cancellationPenaltyNote; }
    public Instant getDepositDueAt() { return depositDueAt; }
    public Instant getBalanceDueAt() { return balanceDueAt; }
    public String getDecisionReason() { return decisionReason; }
    public String getOwnerNote() { return ownerNote; }
    public LocalTime getEstimatedArrivalTime() { return estimatedArrivalTime; }
    public String getGuestNotes() { return guestNotes; }
    public String getAcceptedCancellationVersion() { return acceptedCancellationVersion; }
    public String getAcceptedCancellationSnapshot() { return acceptedCancellationSnapshot; }
    public boolean isGuestCancellationAllowed() {
        return Boolean.TRUE.equals(acceptedGuestCancellationEnabled);
    }
    public Integer getAcceptedCancellationDeadlineHours() { return acceptedCancellationDeadlineHours; }
    public OfflinePaymentMethod getPaymentMethod() { return paymentMethod; }
    public String getPaymentInstructionsSnapshot() { return paymentInstructionsSnapshot; }

    public BigDecimal getTotalPrice() {
        return totalPrice;
    }

    public boolean isPriceManuallySet() {
        return priceManuallySet;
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
