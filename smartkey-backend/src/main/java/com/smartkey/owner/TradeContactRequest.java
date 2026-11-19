package com.smartkey.owner;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TradeContactRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Size(max = 80) String trade,
        @Size(max = 40) String phone,
        @Email @Size(max = 254) String email,
        @Size(max = 1000) String notes) {
}
