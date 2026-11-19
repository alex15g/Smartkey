package com.smartkey.owner;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
public class IncidentController {

    private final IncidentService incidents;

    public IncidentController(IncidentService incidents) {
        this.incidents = incidents;
    }

    @GetMapping("/api/incidents")
    public List<Map<String, Object>> list(@RequestParam(required = false) UUID cabinId,
                                          @RequestParam(required = false) String status,
                                          @AuthenticationPrincipal Jwt jwt) {
        return incidents.listForOwner(userId(jwt), cabinId, status);
    }

    @PostMapping("/api/incidents")
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody IncidentRequest request,
                                                      @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).body(incidents.createByOwner(userId(jwt), request));
    }

    @PatchMapping("/api/incidents/{id}")
    public Map<String, Object> update(@PathVariable UUID id, @Valid @RequestBody IncidentUpdate request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return incidents.update(userId(jwt), id, request);
    }

    @GetMapping("/api/incidents/{id}/history")
    public List<Map<String, Object>> history(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return incidents.history(userId(jwt), id);
    }

    @GetMapping("/api/staff/incidents")
    public List<Map<String, Object>> staffList(@AuthenticationPrincipal Jwt jwt) {
        return incidents.listForStaff(userId(jwt));
    }

    @PostMapping("/api/staff/incidents")
    public ResponseEntity<Map<String, Object>> staffCreate(@Valid @RequestBody IncidentRequest request,
                                                           @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).body(incidents.createByStaff(userId(jwt), request));
    }

    private UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
