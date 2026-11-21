package com.smartkey.cabin.service;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record PublicCabinView(UUID id, String propertySlug, String propertyName, String location, String name,
        String description, int capacity, List<String> facilities, String houseRules, String timezone,
        String currency, LocalTime checkInTime, LocalTime checkOutTime, List<Photo> photos,
        boolean instantBooking, BigDecimal startingPricePerNight, String startingPriceCurrency) {
    public record Photo(UUID id, String url, int order) { }
}
