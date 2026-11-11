package com.smartkey.cabin.web;

import java.util.UUID;

import com.smartkey.cabin.domain.Cabin;

public record CabinResponse(UUID id, String name, String description, int capacity, boolean active) {

    public static CabinResponse from(Cabin cabin) {
        return new CabinResponse(cabin.getId(), cabin.getName(), cabin.getDescription(),
                cabin.getCapacity(), cabin.isActive());
    }
}
