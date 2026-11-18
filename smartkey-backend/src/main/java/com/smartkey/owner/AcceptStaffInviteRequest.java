package com.smartkey.owner;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptStaffInviteRequest(@NotBlank @Size(min = 12, max = 72) String password) {
}
