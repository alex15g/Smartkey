package com.smartkey.device.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

//both fields are optional: a label for the owner and the life of the code in days
public record BackupCodeRequest(
        @Size(max = 60) String label,
        @Min(1) @Max(365) Integer validDays) {
}
