package com.smartkey.device.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

//device id is what the box uses in its mqtt topics, so only safe characters
public record KeyBoxRequest(
        @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9_-]+", message = "only letters, digits, - and _") String deviceId,
        @NotBlank @Size(max = 120) String name) {
}
