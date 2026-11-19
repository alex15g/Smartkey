package com.smartkey.owner;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record FaqRequest(
        @NotBlank @Size(max = 200) String question,
        @NotBlank @Size(max = 2000) String answer,
        @Min(0) @Max(1000) Integer sortOrder) {
}
