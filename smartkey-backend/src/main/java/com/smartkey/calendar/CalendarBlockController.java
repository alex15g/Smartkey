package com.smartkey.calendar;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/calendar/blocks")
public class CalendarBlockController {

    private final CalendarBlockService service;

    public CalendarBlockController(CalendarBlockService service) {
        this.service = service;
    }

    @GetMapping
    public List<CalendarBlockView> list(@RequestParam Instant from, @RequestParam Instant to,
                                        @RequestParam(required = false) UUID cabinId,
                                        @AuthenticationPrincipal Jwt jwt) {
        return service.list(ownerId(jwt), cabinId, from, to);
    }

    @PostMapping("/cabins/{cabinId}")
    public CalendarBlockView create(@PathVariable UUID cabinId, @Valid @RequestBody CalendarBlockRequest request,
                                    @AuthenticationPrincipal Jwt jwt) {
        return service.create(ownerId(jwt), cabinId, request.startAt(), request.endAt(), request.reason());
    }

    @DeleteMapping("/{id}/cabins/{cabinId}")
    public void delete(@PathVariable UUID cabinId, @PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        service.delete(ownerId(jwt), cabinId, id);
    }

    private UUID ownerId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
