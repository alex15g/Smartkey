package com.smartkey.property.service;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record PublicPropertyView(String slug, String name, String description, String location,
        String publicEmail, String publicPhone, LocalTime checkInTime, LocalTime checkOutTime,
        String timezone, String currency, String termsVersion, String termsText,
        String cancellationPolicyVersion, String cancellationPolicy, boolean guestCancellationEnabled,
        int cancellationDeadlineHours, List<PaymentOption> paymentMethods, List<FeaturedCabin> featuredCabins,
        List<FaqItem> faq) {

    public record PaymentOption(String method, String instructions) { }
    public record FaqItem(String question, String answer) { }
    public record FeaturedCabin(UUID id, String name, String description, int capacity, String imageUrl) { }
}
