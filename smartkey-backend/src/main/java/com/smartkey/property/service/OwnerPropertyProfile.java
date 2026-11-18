package com.smartkey.property.service;

import java.time.LocalTime;
import java.util.List;

public record OwnerPropertyProfile(String slug, String name, String description, String location,
        String publicEmail, String publicPhone, boolean publicVisible, LocalTime checkInTime,
        LocalTime checkOutTime, String timezone, String currency, String termsVersion, String termsText,
        String cancellationPolicyVersion, String cancellationPolicy, boolean guestCancellationEnabled,
        int cancellationDeadlineHours, List<PaymentMethodSetting> paymentMethods) {

    public record PaymentMethodSetting(String method, boolean enabled, String instructions) { }
}
