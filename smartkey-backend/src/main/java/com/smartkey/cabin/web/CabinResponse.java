package com.smartkey.cabin.web;

import java.util.UUID;

import com.smartkey.cabin.domain.Cabin;

public record CabinResponse(UUID id, String name, String description, int capacity, boolean active,
                            String houseRules, java.util.List<String> facilities, boolean featured,
                            boolean instantBooking) {

    public static CabinResponse from(Cabin cabin) {
        return new CabinResponse(cabin.getId(), cabin.getName(), cabin.getDescription(), cabin.getCapacity(),
                cabin.isActive(), cabin.getHouseRules(), cabin.getFacilities(), cabin.isFeatured(),
                cabin.isInstantBooking());
    }
}
