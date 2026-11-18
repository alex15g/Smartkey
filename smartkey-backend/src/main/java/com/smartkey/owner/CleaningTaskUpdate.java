package com.smartkey.owner;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CleaningTaskUpdate(@NotBlank String status, @Size(max = 1000) String ownerNote) {
}
