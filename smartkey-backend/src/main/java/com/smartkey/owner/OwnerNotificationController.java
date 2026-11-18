package com.smartkey.owner;

import java.time.Clock;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.shared.error.NotFoundException;

@RestController
@RequestMapping("/api/owner/notifications")
public class OwnerNotificationController {

    private final OwnerNotificationRepository notifications;
    private final Clock clock;

    public OwnerNotificationController(OwnerNotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    @GetMapping
    public OwnerNotificationPage list(@RequestParam(defaultValue = "100") int limit,
                                      @AuthenticationPrincipal Jwt jwt) {
        return notifications.list(UUID.fromString(jwt.getSubject()), limit);
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        if (!notifications.markRead(UUID.fromString(jwt.getSubject()), id, clock.instant())) {
            throw new NotFoundException("notification not found");
        }
        return ResponseEntity.noContent().build();
    }
}
