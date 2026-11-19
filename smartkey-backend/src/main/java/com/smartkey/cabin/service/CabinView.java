package com.smartkey.cabin.service;

import java.util.UUID;

// small read model so other modules never see the entity
public record CabinView(UUID id, int capacity, boolean instantBooking) {
}
