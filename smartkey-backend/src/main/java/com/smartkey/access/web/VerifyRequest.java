package com.smartkey.access.web;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record VerifyRequest(@NotNull UUID cabinId, @NotNull @Pattern(regexp = "\\d{6}") String code) {
}
