package com.smartkey.device.web;

import java.util.List;
import java.util.UUID;
import java.time.Instant;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.device.service.KeyBoxService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/key-boxes")
public class KeyBoxController {

    private final KeyBoxService service;

    public KeyBoxController(KeyBoxService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<KeyBoxResponse> register(@Valid @RequestBody KeyBoxRequest request,
                                                   @AuthenticationPrincipal Jwt jwt) {
        var view = service.register(ownerId(jwt), request.deviceId(), request.name());
        return ResponseEntity.status(201).body(KeyBoxResponse.from(view));
    }

    @GetMapping
    public List<KeyBoxResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(ownerId(jwt)).stream().map(KeyBoxResponse::from).toList();
    }

    @PostMapping("/{keyBoxId}/slots")
    public ResponseEntity<KeyBoxResponse> assignCabin(@PathVariable UUID keyBoxId,
                                                      @Valid @RequestBody SlotRequest request,
                                                      @AuthenticationPrincipal Jwt jwt) {
        var view = service.assignCabin(ownerId(jwt), keyBoxId, request.slotNumber(), request.cabinId());
        return ResponseEntity.status(201).body(KeyBoxResponse.from(view));
    }

    @GetMapping("/{keyBoxId}/events")
    public List<DeviceEventResponse> events(@PathVariable UUID keyBoxId,
                                            @RequestParam(defaultValue = "50") int limit,
                                            @RequestParam(required = false) Instant beforeAt,
                                            @RequestParam(required = false) UUID beforeId,
                                            @AuthenticationPrincipal Jwt jwt) {
        return service.events(ownerId(jwt), keyBoxId, limit, beforeAt, beforeId, false)
                .stream().map(DeviceEventResponse::from).toList();
    }

    @GetMapping("/{keyBoxId}/alerts")
    public List<DeviceEventResponse> alerts(@PathVariable UUID keyBoxId,
                                            @RequestParam(defaultValue = "50") int limit,
                                            @RequestParam(required = false) Instant beforeAt,
                                            @RequestParam(required = false) UUID beforeId,
                                            @AuthenticationPrincipal Jwt jwt) {
        return service.events(ownerId(jwt), keyBoxId, limit, beforeAt, beforeId, true)
                .stream().map(DeviceEventResponse::from).toList();
    }

    @GetMapping("/{keyBoxId}/commands")
    public List<DeviceCommandResponse> commands(@PathVariable UUID keyBoxId,
                                                @RequestParam(defaultValue = "50") int limit,
                                                @AuthenticationPrincipal Jwt jwt) {
        return service.commands(ownerId(jwt), keyBoxId, limit).stream().map(DeviceCommandResponse::from).toList();
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
