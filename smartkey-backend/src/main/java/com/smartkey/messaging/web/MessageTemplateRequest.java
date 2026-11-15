package com.smartkey.messaging.web;

import com.smartkey.messaging.domain.MessageType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record MessageTemplateRequest(@NotNull MessageType type,
                                     @NotBlank @Size(max = 255) String subjectTemplate,
                                     @NotBlank @Size(max = 20_000) String bodyTemplate) {
}
