package com.smartkey.messaging.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.messaging.domain.GuestMessageView;
import com.smartkey.messaging.service.GuestMessageQueryService;

@RestController
@RequestMapping("/api/messages")
public class GuestMessageController {

    private final GuestMessageQueryService messages;

    public GuestMessageController(GuestMessageQueryService messages) {
        this.messages = messages;
    }

    @GetMapping
    public List<GuestMessageView> list(@RequestParam(defaultValue = "50") int limit,
                                       @RequestParam(required = false) Instant beforeAt,
                                       @RequestParam(required = false) UUID beforeId,
                                       @AuthenticationPrincipal Jwt jwt) {
        return messages.list(ownerId(jwt), beforeAt, beforeId, limit);
    }

    @GetMapping("/{id}")
    public GuestMessageView get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return messages.get(id, ownerId(jwt));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        messages.cancel(id, ownerId(jwt));
        return ResponseEntity.noContent().build();
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
