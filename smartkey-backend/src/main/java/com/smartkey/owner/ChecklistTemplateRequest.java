package com.smartkey.owner;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ChecklistTemplateRequest(
        @NotNull @Size(max = 50) List<@NotBlank @Size(max = 160) String> items,
        boolean required) {
}
