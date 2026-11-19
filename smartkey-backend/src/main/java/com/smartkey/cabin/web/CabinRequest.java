package com.smartkey.cabin.web;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CabinRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 2000) String description,
        @Min(1) int capacity,
        @Size(max = 4000) String houseRules,
        @Size(max = 40) List<@Size(max = 100) String> facilities,
        boolean featured,
        Boolean instantBooking) {
}
