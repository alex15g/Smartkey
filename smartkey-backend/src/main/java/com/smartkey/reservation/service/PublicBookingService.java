package com.smartkey.reservation.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.property.domain.PropertyRepository;
import com.smartkey.privacy.PrivacyProperties;
import com.smartkey.property.domain.PropertyPaymentOptionRepository;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationSource;
import com.smartkey.reservation.domain.ReservationStatus;
import com.smartkey.reservation.web.PublicReservationRequest;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class PublicBookingService {

    private final PropertyRepository properties;
    private final PropertyPaymentOptionRepository paymentOptions;
    private final CabinRepository cabins;
    private final ReservationService reservations;
    private final GuestLinkGateway guestLinks;
    private final PrivacyProperties privacy;
    private final Clock clock;

    public PublicBookingService(PropertyRepository properties, PropertyPaymentOptionRepository paymentOptions,
                                CabinRepository cabins, ReservationService reservations, GuestLinkGateway guestLinks,
                                PrivacyProperties privacy, Clock clock) {
        this.properties = properties;
        this.paymentOptions = paymentOptions;
        this.cabins = cabins;
        this.reservations = reservations;
        this.guestLinks = guestLinks;
        this.privacy = privacy;
        this.clock = clock;
    }

    @Transactional
    public PublicBookingResult create(String slug, PublicReservationRequest request, String idempotencyKey) {
        if (slug == null || slug.isBlank()) throw new BusinessRuleException("property slug is required");
        slug = slug.trim().toLowerCase(Locale.ROOT);
        if (request.propertySlug() != null && !request.propertySlug().isBlank()
                && !slug.equals(request.propertySlug().trim().toLowerCase(Locale.ROOT))) {
            throw new BusinessRuleException("property slug does not match the request path");
        }
        var property = properties.findBySlugAndPublicVisibleTrue(slug)
                .orElseThrow(() -> new NotFoundException("property not found"));
        cabins.findPublicByIdAndPropertySlug(request.cabinId(), slug)
                .orElseThrow(() -> new NotFoundException("cabin not found"));
        ZoneId timezone = ZoneId.of(property.getTimezone());
        if (!request.checkIn().atZone(timezone).toLocalTime().equals(property.getCheckInTime())
                || !request.checkOut().atZone(timezone).toLocalTime().equals(property.getCheckOutTime())) {
            throw new BusinessRuleException("reservation times must match the property's local check-in and check-out times");
        }
        if (!property.getTermsVersion().equals(request.termsVersion())
                || !property.getCancellationPolicyVersion().equals(request.cancellationPolicyVersion())) {
            throw new BusinessRuleException("booking terms changed; reload the property page and accept again");
        }
        var payment = paymentOptions.findByPropertyIdAndMethod(property.getId(), request.paymentMethod())
                .filter(option -> option.isEnabled() && !option.getInstructions().isBlank())
                .orElseThrow(() -> new BusinessRuleException("selected payment method is unavailable"));
        Instant acceptedAt = clock.instant();
        CreateReservationCommand command = new CreateReservationCommand(request.cabinId(),
                request.guestName().trim(), request.guestEmail().trim().toLowerCase(Locale.ROOT),
                request.guestCount(), request.checkIn(), request.checkOut(), ReservationSource.DIRECT,
                request.estimatedArrivalTime(), clean(request.guestNotes()), acceptedAt,
                property.getTermsVersion(), property.getTermsText(), property.getCancellationPolicyVersion(),
                property.getCancellationPolicy(), property.isGuestCancellationEnabled(),
                property.getCancellationDeadlineHours(), request.paymentMethod(), payment.getInstructions(),
                privacy.noticeVersion(), normalizedExtras(request.extraIds()), normalizedCoupon(request.couponCode()));
        Reservation created = reservations.create(command, idempotencyKey,
                "public:" + request.guestEmail().trim().toLowerCase(Locale.ROOT));
        //same url on an idempotent replay, no link for a reservation that is no longer open
        boolean open = created.getStatus() == ReservationStatus.PENDING
                || created.getStatus() == ReservationStatus.CONFIRMED;
        return new PublicBookingResult(created, open ? guestLinks.guestUrlFor(created.getId()) : null);
    }

    private String clean(String value) { return value == null ? null : value.trim(); }

    //the same extras in any order are the same booking, so a replay with the same key matches
    private List<UUID> normalizedExtras(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().distinct().sorted().toList();
    }

    private String normalizedCoupon(String code) {
        return code == null || code.isBlank() ? null : code.trim().toUpperCase(Locale.ROOT);
    }
}
