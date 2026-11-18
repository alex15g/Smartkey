package com.smartkey.calendar;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.shared.error.ConflictException;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/calendar/holds")
public class ReservationHoldController {

    private final ReservationHoldService holds;

    public ReservationHoldController(ReservationHoldService holds) {
        this.holds = holds;
    }

    @GetMapping
    public List<ReservationHoldView> list(@RequestParam(required = false) UUID cabinId,
                                          @RequestParam Instant from, @RequestParam Instant to,
                                          @AuthenticationPrincipal Jwt jwt) {
        return holds.list(ownerId(jwt), cabinId, from, to);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationHoldView create(@Valid @RequestBody ReservationHoldRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return holds.create(ownerId(jwt), request);
    }

    @DeleteMapping("/{holdId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID holdId, @AuthenticationPrincipal Jwt jwt) {
        holds.delete(ownerId(jwt), holdId);
    }

    private UUID ownerId(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null) throw new ConflictException("owner authentication is required");
        return UUID.fromString(jwt.getSubject());
    }
}
