package com.smartkey.auth.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(@NotBlank String token,
                                   @NotBlank @Size(min = 12, max = 72) String newPassword) {
}
