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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/recurring-tasks")
public class RecurringTaskController {

    private final RecurringTaskService tasks;

    public RecurringTaskController(RecurringTaskService tasks) {
        this.tasks = tasks;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) UUID cabinId,
                                          @AuthenticationPrincipal Jwt jwt) {
        return tasks.list(ownerId(jwt), cabinId);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody RecurringTaskRequest request,
                                                      @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).body(tasks.create(ownerId(jwt), request));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable UUID id, @Valid @RequestBody RecurringTaskRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return tasks.update(ownerId(jwt), id, request);
    }

    @PatchMapping("/{id}/active")
    public Map<String, Object> setActive(@PathVariable UUID id, @RequestBody Map<String, Boolean> body,
                                         @AuthenticationPrincipal Jwt jwt) {
        return tasks.setActive(ownerId(jwt), id, Boolean.TRUE.equals(body.get("active")));
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
