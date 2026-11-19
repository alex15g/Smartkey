package com.smartkey.property.service;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.domain.CabinPhotoRepository;
import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.owner.AuditChanges;
import com.smartkey.owner.FaqService;
import com.smartkey.owner.OwnerAuditService;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyPaymentOption;
import com.smartkey.property.domain.PropertyPaymentOptionRepository;
import com.smartkey.property.domain.PropertyRepository;
import com.smartkey.property.web.UpdateOwnerPropertyProfileRequest;
import com.smartkey.reservation.domain.OfflinePaymentMethod;
import com.smartkey.shared.error.BusinessRuleException;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.shared.error.NotFoundException;

@Service
public class PropertyProfileService {

    private final PropertyRepository properties;
    private final PropertyPaymentOptionRepository paymentOptions;
    private final CabinRepository cabins;
    private final CabinPhotoRepository photos;
    private final OwnerAuditService audit;
    private final FaqService faq;
    private final Clock clock;

    public PropertyProfileService(PropertyRepository properties, PropertyPaymentOptionRepository paymentOptions,
                                  CabinRepository cabins, CabinPhotoRepository photos, OwnerAuditService audit,
                                  FaqService faq, Clock clock) {
        this.properties = properties;
        this.paymentOptions = paymentOptions;
        this.cabins = cabins;
        this.photos = photos;
        this.audit = audit;
        this.faq = faq;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PublicPropertyView publicProfile(String slug) {
        Property property = properties.findBySlugAndPublicVisibleTrue(slug)
                .orElseThrow(() -> new NotFoundException("property not found"));
        List<PublicPropertyView.FeaturedCabin> featured = cabins.findFeaturedPublicByPropertySlug(slug).stream()
                .map(this::featured).toList();
        List<PublicPropertyView.PaymentOption> methods = paymentOptions
                .findAllByPropertyIdOrderByMethod(property.getId()).stream()
                .filter(PropertyPaymentOption::isEnabled)
                .map(option -> new PublicPropertyView.PaymentOption(option.getMethod().name(), option.getInstructions()))
                .toList();
        return new PublicPropertyView(property.getSlug(), property.getName(), property.getDescription(),
                property.getLocation(), property.getPublicEmail(), property.getPublicPhone(), property.getCheckInTime(),
                property.getCheckOutTime(), property.getTimezone(), property.getCurrency(), property.getTermsVersion(),
                property.getTermsText(), property.getCancellationPolicyVersion(), property.getCancellationPolicy(),
                property.isGuestCancellationEnabled(), property.getCancellationDeadlineHours(), methods, featured,
                faq.forProperty(property.getId()).stream()
                        .map(item -> new PublicPropertyView.FaqItem(item.question(), item.answer())).toList());
    }

    @Transactional(readOnly = true)
    public List<PublicPropertySummary> publicList() {
        return properties.findAllByPublicVisibleTrueOrderBySlugAsc().stream()
                .map(property -> new PublicPropertySummary(property.getSlug(), property.getUpdatedAt())).toList();
    }

    @Transactional(readOnly = true)
    public OwnerPropertyProfile ownerProfile(UUID ownerId) {
        Property property = ownerProperty(ownerId);
        Map<OfflinePaymentMethod, PropertyPaymentOption> configured = paymentOptions
                .findAllByPropertyIdOrderByMethod(property.getId()).stream()
                .collect(Collectors.toMap(PropertyPaymentOption::getMethod, Function.identity()));
        List<OwnerPropertyProfile.PaymentMethodSetting> methods = java.util.Arrays.stream(OfflinePaymentMethod.values())
                .map(method -> {
                    PropertyPaymentOption option = configured.get(method);
                    return option == null
                            ? new OwnerPropertyProfile.PaymentMethodSetting(method.name(), false, "")
                            : new OwnerPropertyProfile.PaymentMethodSetting(method.name(), option.isEnabled(),
                                    option.getInstructions());
                }).toList();
        return ownerView(property, methods);
    }

    @Transactional
    public OwnerPropertyProfile update(UUID ownerId, UpdateOwnerPropertyProfileRequest request) {
        Property property = ownerProperty(ownerId);
        String slug = request.slug().trim().toLowerCase(Locale.ROOT);
        if (properties.existsBySlugAndIdNot(slug, property.getId())) {
            throw new ConflictException("property slug is already in use");
        }
        if (request.publicVisible() && (request.termsText().isBlank() || request.cancellationPolicy().isBlank())) {
            throw new BusinessRuleException("terms and cancellation policy are required before publishing");
        }
        try {
            ZoneId.of(request.timezone());
        } catch (RuntimeException ex) {
            throw new BusinessRuleException("timezone is invalid");
        }
        Map<OfflinePaymentMethod, UpdateOwnerPropertyProfileRequest.PaymentMethodSetting> methods =
                new java.util.EnumMap<>(OfflinePaymentMethod.class);
        for (var setting : request.paymentMethods()) {
            OfflinePaymentMethod method = OfflinePaymentMethod.valueOf(setting.method());
            if (methods.putIfAbsent(method, setting) != null) {
                throw new BusinessRuleException("configure each supported offline payment method once");
            }
        }
        if (methods.size() != EnumSet.allOf(OfflinePaymentMethod.class).size()) {
            throw new BusinessRuleException("configure each supported offline payment method once");
        }
        for (var method : methods.values()) {
            if (method.enabled() && (method.instructions() == null || method.instructions().isBlank())) {
                throw new BusinessRuleException("enabled payment methods require instructions");
            }
        }
        if (request.publicVisible() && methods.values().stream().noneMatch(
                UpdateOwnerPropertyProfileRequest.PaymentMethodSetting::enabled)) {
            throw new BusinessRuleException("at least one offline payment method is required before publishing");
        }

        //short values show old and new, text and contact data only name the field
        AuditChanges changes = new AuditChanges()
                .value("name", property.getName(), request.name().trim())
                .value("slug", property.getSlug(), slug)
                .value("publicVisible", property.isPublicVisible(), request.publicVisible())
                .value("checkInTime", property.getCheckInTime(), request.checkInTime())
                .value("checkOutTime", property.getCheckOutTime(), request.checkOutTime())
                .value("timezone", property.getTimezone(), request.timezone())
                .value("currency", property.getCurrency(), request.currency())
                .value("termsVersion", property.getTermsVersion(), request.termsVersion().trim())
                .value("cancellationPolicyVersion", property.getCancellationPolicyVersion(),
                        request.cancellationPolicyVersion().trim())
                .value("guestCancellationEnabled", property.isGuestCancellationEnabled(),
                        request.guestCancellationEnabled())
                .value("cancellationDeadlineHours", property.getCancellationDeadlineHours(),
                        request.cancellationDeadlineHours())
                .touched("description", property.getDescription(), clean(request.description()))
                .touched("location", property.getLocation(), request.location().trim())
                .touched("publicEmail", property.getPublicEmail(), clean(request.publicEmail()))
                .touched("publicPhone", property.getPublicPhone(), clean(request.publicPhone()))
                .touched("termsText", property.getTermsText(), request.termsText().trim())
                .touched("cancellationPolicy", property.getCancellationPolicy(), request.cancellationPolicy().trim());
        property.updateName(request.name().trim());
        property.touch(clock.instant());
        property.updatePublicProfile(slug, clean(request.description()), request.location().trim(),
                clean(request.publicEmail()), clean(request.publicPhone()), request.publicVisible(),
                request.checkInTime(), request.checkOutTime(), request.timezone(), request.currency(),
                request.termsVersion().trim(), request.termsText().trim(), request.cancellationPolicyVersion().trim(),
                request.cancellationPolicy().trim(), request.guestCancellationEnabled(),
                request.cancellationDeadlineHours());
        Map<OfflinePaymentMethod, PropertyPaymentOption> existingOptions = paymentOptions
                .findAllByPropertyIdOrderByMethod(property.getId()).stream()
                .collect(Collectors.toMap(PropertyPaymentOption::getMethod, Function.identity()));
        List<PropertyPaymentOption> updated = new ArrayList<>();
        for (OfflinePaymentMethod method : OfflinePaymentMethod.values()) {
            var setting = methods.get(method);
            PropertyPaymentOption option = existingOptions.get(method);
            changes.value("payment." + method + " enabled", option != null && option.isEnabled(), setting.enabled())
                    .touched("payment." + method + " instructions", option == null ? "" : option.getInstructions(),
                            clean(setting.instructions()));
            if (option == null) {
                option = new PropertyPaymentOption(property, method, setting.enabled(), clean(setting.instructions()));
            } else {
                option.update(setting.enabled(), clean(setting.instructions()));
            }
            updated.add(option);
        }
        paymentOptions.saveAll(updated);
        audit.record(ownerId, "PROPERTY_PROFILE_UPDATED", "PROPERTY", property.getId(), changes.toDetail());
        return ownerView(property, methods.values().stream()
                .map(item -> new OwnerPropertyProfile.PaymentMethodSetting(item.method(), item.enabled(),
                        clean(item.instructions())))
                .sorted((a, b) -> a.method().compareTo(b.method())).toList());
    }

    private Property ownerProperty(UUID ownerId) {
        return properties.findByOwnerId(ownerId).orElseThrow(() -> new NotFoundException("property not found"));
    }

    private PublicPropertyView.FeaturedCabin featured(Cabin cabin) {
        String image = photos.findAllByCabinIdOrderBySortOrderAsc(cabin.getId()).stream().findFirst()
                .map(photo -> "/api/public/cabin-images/" + photo.getId()).orElse(null);
        return new PublicPropertyView.FeaturedCabin(cabin.getId(), cabin.getName(), cabin.getDescription(),
                cabin.getCapacity(), image);
    }

    private OwnerPropertyProfile ownerView(Property property,
            List<OwnerPropertyProfile.PaymentMethodSetting> methods) {
        return new OwnerPropertyProfile(property.getSlug(), property.getName(), property.getDescription(),
                property.getLocation(), property.getPublicEmail(), property.getPublicPhone(),
                property.isPublicVisible(), property.getCheckInTime(), property.getCheckOutTime(),
                property.getTimezone(), property.getCurrency(), property.getTermsVersion(), property.getTermsText(),
                property.getCancellationPolicyVersion(), property.getCancellationPolicy(),
                property.isGuestCancellationEnabled(), property.getCancellationDeadlineHours(), methods);
    }

    private String clean(String value) { return value == null ? "" : value.trim(); }
}
