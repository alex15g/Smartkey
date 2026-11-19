package com.smartkey.property.domain;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

import com.smartkey.auth.domain.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "properties")
public class Property {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, unique = true, length = 140)
    private String slug;

    @Column(nullable = false, columnDefinition = "text")
    private String description = "";

    @Column(nullable = false, length = 300)
    private String location = "";

    @Column(name = "public_email", length = 254)
    private String publicEmail;

    @Column(name = "public_phone", length = 40)
    private String publicPhone;

    @Column(name = "public_visible", nullable = false)
    private boolean publicVisible;

    @Column(name = "check_in_time", nullable = false)
    private LocalTime checkInTime;

    @Column(name = "check_out_time", nullable = false)
    private LocalTime checkOutTime;

    @Column(nullable = false, length = 80)
    private String timezone;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "terms_version", nullable = false, length = 80)
    private String termsVersion;

    @Column(name = "terms_text", nullable = false, columnDefinition = "text")
    private String termsText;

    @Column(name = "cancellation_policy_version", nullable = false, length = 80)
    private String cancellationPolicyVersion;

    @Column(name = "cancellation_policy", nullable = false, columnDefinition = "text")
    private String cancellationPolicy;

    @Column(name = "guest_cancellation_enabled", nullable = false)
    private boolean guestCancellationEnabled;

    @Column(name = "cancellation_deadline_hours", nullable = false)
    private int cancellationDeadlineHours;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Property() {
        // for JPA
    }

    public Property(User owner, String name, Instant createdAt) {
        this.owner = owner;
        this.name = name;
        this.slug = slugFor(name) + "-" + UUID.randomUUID().toString().substring(0, 8);
        this.description = "";
        this.location = "";
        this.publicVisible = false;
        this.checkInTime = LocalTime.of(15, 0);
        this.checkOutTime = LocalTime.of(11, 0);
        this.timezone = "UTC";
        this.currency = "EUR";
        this.termsVersion = "v1";
        this.termsText = "";
        this.cancellationPolicyVersion = "v1";
        this.cancellationPolicy = "";
        this.guestCancellationEnabled = false;
        this.cancellationDeadlineHours = 24;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public void updatePublicProfile(String slug, String description, String location, String publicEmail,
                                    String publicPhone, boolean publicVisible, LocalTime checkInTime,
                                    LocalTime checkOutTime, String timezone, String currency,
                                    String termsVersion, String termsText, String cancellationPolicyVersion,
                                    String cancellationPolicy, boolean guestCancellationEnabled,
                                    int cancellationDeadlineHours) {
        this.slug = slug;
        this.description = description;
        this.location = location;
        this.publicEmail = publicEmail;
        this.publicPhone = publicPhone;
        this.publicVisible = publicVisible;
        this.checkInTime = checkInTime;
        this.checkOutTime = checkOutTime;
        this.timezone = timezone;
        this.currency = currency;
        this.termsVersion = termsVersion;
        this.termsText = termsText;
        this.cancellationPolicyVersion = cancellationPolicyVersion;
        this.cancellationPolicy = cancellationPolicy;
        this.guestCancellationEnabled = guestCancellationEnabled;
        this.cancellationDeadlineHours = cancellationDeadlineHours;
    }

    public void updateName(String name) { this.name = name; }

    public void touch(Instant now) { this.updatedAt = now; }

    private static String slugFor(String name) {
        String slug = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
        return slug.isBlank() ? "property" : slug;
    }

    public UUID getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public String getName() {
        return name;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getSlug() { return slug; }

    public Instant getUpdatedAt() { return updatedAt; }
    public String getDescription() { return description; }
    public String getLocation() { return location; }
    public String getPublicEmail() { return publicEmail; }
    public String getPublicPhone() { return publicPhone; }
    public boolean isPublicVisible() { return publicVisible; }
    public LocalTime getCheckInTime() { return checkInTime; }
    public LocalTime getCheckOutTime() { return checkOutTime; }
    public String getTimezone() { return timezone; }
    public String getCurrency() { return currency; }
    public String getTermsVersion() { return termsVersion; }
    public String getTermsText() { return termsText; }
    public String getCancellationPolicyVersion() { return cancellationPolicyVersion; }
    public String getCancellationPolicy() { return cancellationPolicy; }
    public boolean isGuestCancellationEnabled() { return guestCancellationEnabled; }
    public int getCancellationDeadlineHours() { return cancellationDeadlineHours; }
}
