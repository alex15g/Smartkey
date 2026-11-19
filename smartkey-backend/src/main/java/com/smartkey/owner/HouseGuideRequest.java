package com.smartkey.owner;

import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

//a null cabinId means the section is shown for every cabin of the property
public record HouseGuideRequest(
        UUID cabinId,
        @NotBlank @Size(max = 120) String title,
        @NotBlank @Size(max = 4000) String body,
        @Min(0) @Max(1000) Integer sortOrder) {
}
