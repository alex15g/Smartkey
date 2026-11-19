package com.smartkey.messaging.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.messaging.service.MessageTemplateService;

@RestController
@RequestMapping("/api/message-templates")
public class MessageTemplateController {

    private final MessageTemplateService templates;

    public MessageTemplateController(MessageTemplateService templates) {
        this.templates = templates;
    }

    @GetMapping
    public List<MessageTemplateResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return templates.list(ownerId(jwt));
    }

    @PostMapping
    public ResponseEntity<MessageTemplateResponse> create(@Valid @RequestBody MessageTemplateRequest request,
                                                           @AuthenticationPrincipal Jwt jwt) {
        MessageTemplateResponse response = templates.create(ownerId(jwt), request);
        return ResponseEntity.created(URI.create("/api/message-templates/" + response.id())).body(response);
    }

    //stateless: renders the posted text with sample values and stores nothing
    @PostMapping("/preview")
    public MessageTemplatePreviewResponse preview(@Valid @RequestBody MessageTemplateRequest request) {
        return templates.preview(request);
    }

    @PutMapping("/{id}")
    public MessageTemplateResponse update(@PathVariable UUID id, @Valid @RequestBody MessageTemplateRequest request,
                                          @AuthenticationPrincipal Jwt jwt) {
        return templates.update(id, ownerId(jwt), request);
    }

    @PatchMapping("/{id}/enabled")
    public MessageTemplateResponse setEnabled(@PathVariable UUID id, @Valid @RequestBody TemplateEnabledRequest request,
                                              @AuthenticationPrincipal Jwt jwt) {
        return templates.setEnabled(id, ownerId(jwt), request.enabled());
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    public record TemplateEnabledRequest(boolean enabled) {
    }
}
