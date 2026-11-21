package com.smartkey.access.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

//the uid is checked by the service after it is normalized, a bad value is never echoed back
public record StaffCardRequest(
        @NotBlank @Size(max = 60) String label,
        @NotBlank @Size(max = 40) String uid,
        @NotEmpty @Size(max = 50) List<@NotNull UUID> cabinIds) {

    //the uid must not reach a log through the record text
    @Override
    public String toString() {
        return "StaffCardRequest[label=" + label + "]";
    }
}
