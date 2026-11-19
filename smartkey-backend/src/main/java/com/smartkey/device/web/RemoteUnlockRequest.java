package com.smartkey.device.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

//the reason is trimmed by the service, so only its length is checked here
public record RemoteUnlockRequest(
        @NotNull @Size(min = 5, max = 200) String reason) {
}
