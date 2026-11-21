package com.smartkey.access.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

//the uid of a card can not be changed, a new card is registered instead
public record StaffCardUpdateRequest(
        @NotBlank @Size(max = 60) String label,
        @NotEmpty @Size(max = 50) List<@NotNull UUID> cabinIds) {
}
