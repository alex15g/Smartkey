package com.smartkey.owner;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
public class OwnerOperationsController {

    private final OwnerOperationsService operations;

    public OwnerOperationsController(OwnerOperationsService operations) {
        this.operations = operations;
    }

    @GetMapping("/api/cleaning/tasks")
    public List<Map<String, Object>> cleaningTasks(@RequestParam Instant from, @RequestParam Instant to,
                                                   @RequestParam(required = false) UUID cabinId,
                                                   @AuthenticationPrincipal Jwt jwt) {
        return operations.cleaningTasks(ownerId(jwt), from, to, cabinId);
    }

    @PatchMapping("/api/cleaning/tasks/{id}")
    public Map<String, Object> updateCleaningTask(@PathVariable UUID id, @Valid @RequestBody CleaningTaskUpdate request,
                                                   @AuthenticationPrincipal Jwt jwt) {
        return operations.updateCleaningTask(ownerId(jwt), id, request.status(), request.ownerNote());
    }

    @PostMapping("/api/cleaning/tasks/{id}/share-link")
    public Map<String, String> shareCleaningTask(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        String token = operations.createCleaningShareLink(ownerId(jwt), id);
        return Map.of("token", token, "path", "/cleaning/" + token);
    }

    @PostMapping("/api/public/cleaning-tasks/{token}")
    public ResponseEntity<Map<String, Object>> updatePublicCleaningTask(@PathVariable String token,
                                                                         @Valid @RequestBody CleaningTaskUpdate request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Referrer-Policy", "no-referrer")
                .body(operations.updatePublicCleaningTask(token, request.status()));
    }

    @GetMapping("/api/public/cleaning-tasks/{token}")
    public ResponseEntity<Map<String, Object>> publicCleaningTask(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Referrer-Policy", "no-referrer")
                .body(operations.publicCleaningTask(token));
    }

    @GetMapping("/api/maintenance/tickets")
    public List<Map<String, Object>> maintenanceTickets(@RequestParam(required = false) UUID cabinId,
                                                         @RequestParam(required = false) String status,
                                                         @AuthenticationPrincipal Jwt jwt) {
        return operations.maintenanceTickets(ownerId(jwt), cabinId, status);
    }

    @PostMapping("/api/maintenance/tickets")
    public Map<String, Object> createMaintenanceTicket(@Valid @RequestBody MaintenanceTicketRequest request,
                                                        @AuthenticationPrincipal Jwt jwt) {
        return operations.createMaintenanceTicket(ownerId(jwt), request);
    }

    @PatchMapping("/api/maintenance/tickets/{id}")
    public Map<String, Object> updateMaintenanceTicket(@PathVariable UUID id,
                                                        @Valid @RequestBody MaintenanceTicketUpdate request,
                                                        @AuthenticationPrincipal Jwt jwt) {
        return operations.updateMaintenanceTicket(ownerId(jwt), id, request);
    }

    @GetMapping("/api/maintenance/tickets/{id}/history")
    public List<Map<String, Object>> maintenanceHistory(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return operations.maintenanceHistory(ownerId(jwt), id);
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
