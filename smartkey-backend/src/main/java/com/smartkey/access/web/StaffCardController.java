package com.smartkey.access.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.access.service.StaffCardService;

import jakarta.validation.Valid;

//rfid cards of the staff, a card or cabin of another owner answers not found
@RestController
@RequestMapping("/api/staff-cards")
public class StaffCardController {

    private final StaffCardService service;

    public StaffCardController(StaffCardService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<StaffCardResponse> create(@Valid @RequestBody StaffCardRequest request,
                                                    @AuthenticationPrincipal Jwt jwt) {
        var card = service.create(ownerId(jwt), request.label(), request.uid(), request.cabinIds());
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(StaffCardResponse.from(card));
    }

    @GetMapping
    public List<StaffCardResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(ownerId(jwt)).stream().map(StaffCardResponse::from).toList();
    }

    @PatchMapping("/{cardId}")
    public StaffCardResponse update(@PathVariable UUID cardId, @Valid @RequestBody StaffCardUpdateRequest request,
                                    @AuthenticationPrincipal Jwt jwt) {
        return StaffCardResponse.from(service.update(ownerId(jwt), cardId, request.label(), request.cabinIds()));
    }

    @DeleteMapping("/{cardId}")
    public ResponseEntity<Void> revoke(@PathVariable UUID cardId, @AuthenticationPrincipal Jwt jwt) {
        service.revoke(ownerId(jwt), cardId);
        return ResponseEntity.noContent().build();
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
