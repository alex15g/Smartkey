package com.smartkey.owner;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

@RestController
@RequestMapping("/api/staff")
public class StaffPortalController {

    private final StaffInviteService staff;

    public StaffPortalController(StaffInviteService staff) {
        this.staff = staff;
    }

    @GetMapping("/cleaning/tasks")
    public List<Map<String, Object>> cleaningTasks(@RequestParam Instant from, @RequestParam Instant to,
                                                   @AuthenticationPrincipal Jwt jwt) {
        return staff.staffCleaningTasks(staffId(jwt), new StaffInviteService.InstantRange(from, to));
    }

    @PatchMapping("/cleaning/tasks/{id}")
    public Map<String, Object> updateCleaningTask(@PathVariable UUID id,
                                                  @Valid @RequestBody StaffCleaningUpdate request,
                                                  @AuthenticationPrincipal Jwt jwt) {
        return staff.updateStaffCleaningTask(staffId(jwt), id, request.status());
    }

    @GetMapping("/reservations")
    public List<Map<String, Object>> reservations(@RequestParam Instant from, @RequestParam Instant to,
                                                   @AuthenticationPrincipal Jwt jwt) {
        return staff.staffReservations(staffId(jwt), new StaffInviteService.InstantRange(from, to));
    }

    private UUID staffId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    public record StaffCleaningUpdate(@NotBlank String status) {
    }
}
