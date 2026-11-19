package com.smartkey.ical;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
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

import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.web.CreateReservationRequest;
import com.smartkey.reservation.web.ReservationResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/ical")
public class IcalController {

    private final IcalService service;
    private final IcalLinkService links;

    public IcalController(IcalService service, IcalLinkService links) {
        this.service = service;
        this.links = links;
    }

    @GetMapping("/import-feeds")
    public List<IcalImportFeedView> imports(@RequestParam(required = false) UUID cabinId,
                                            @AuthenticationPrincipal Jwt jwt) {
        return service.importFeeds(ownerId(jwt), cabinId);
    }

    @PostMapping("/import-feeds/cabins/{cabinId}")
    public IcalImportFeedView addImport(@PathVariable UUID cabinId, @Valid @RequestBody IcalImportFeedRequest request,
                                        @AuthenticationPrincipal Jwt jwt) {
        return service.addImportFeed(ownerId(jwt), cabinId, request.url());
    }

    @PostMapping("/import-feeds/{feedId}/sync")
    public IcalImportFeedView sync(@PathVariable UUID feedId, @AuthenticationPrincipal Jwt jwt) {
        UUID owner = ownerId(jwt);
        service.requireOwnedFeed(owner, feedId);
        service.sync(feedId);
        return service.importFeeds(owner, null).stream().filter(feed -> feed.id().equals(feedId)).findFirst().orElseThrow();
    }

    @DeleteMapping("/import-feeds/{feedId}")
    public ResponseEntity<Void> deleteImport(@PathVariable UUID feedId, @AuthenticationPrincipal Jwt jwt) {
        service.deleteImportFeed(ownerId(jwt), feedId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/events")
    public List<IcalImportEventView> events(@RequestParam Instant from, @RequestParam Instant to,
                                           @RequestParam(required = false) UUID cabinId,
                                           @RequestParam(defaultValue = "false") boolean includeRemoved,
                                           @AuthenticationPrincipal Jwt jwt) {
        return service.events(ownerId(jwt), cabinId, from, to, includeRemoved);
    }

    @GetMapping("/events/{eventId}/candidates")
    public List<IcalLinkCandidateView> candidates(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt) {
        return links.candidates(ownerId(jwt), eventId);
    }

    @PostMapping("/events/{eventId}/link")
    public IcalImportEventView link(@PathVariable UUID eventId, @Valid @RequestBody IcalLinkRequest request,
                                    @AuthenticationPrincipal Jwt jwt) {
        return links.link(ownerId(jwt), eventId, request.reservationId());
    }

    @DeleteMapping("/events/{eventId}/link")
    public ResponseEntity<Void> unlink(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt) {
        links.unlink(ownerId(jwt), eventId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/events/{eventId}/reservation")
    public ResponseEntity<ReservationResponse> claim(@PathVariable UUID eventId,
                                                     @Valid @RequestBody CreateReservationRequest request,
                                                     @AuthenticationPrincipal Jwt jwt) {
        Reservation created = links.createClaimingReservation(ownerId(jwt), eventId, request);
        return ResponseEntity.created(URI.create("/api/reservations/" + created.getId()))
                .body(ReservationResponse.from(created));
    }

    @GetMapping("/export-feeds/cabins/{cabinId}")
    public IcalExportFeedView exportStatus(@PathVariable UUID cabinId, @AuthenticationPrincipal Jwt jwt) {
        return service.exportStatus(ownerId(jwt), cabinId);
    }

    @PostMapping("/export-feeds/cabins/{cabinId}")
    public IcalExportFeedView rotateExport(@PathVariable UUID cabinId, @AuthenticationPrincipal Jwt jwt) {
        return service.rotateExportFeed(ownerId(jwt), cabinId);
    }

    @DeleteMapping("/export-feeds/cabins/{cabinId}")
    public ResponseEntity<Void> revokeExport(@PathVariable UUID cabinId, @AuthenticationPrincipal Jwt jwt) {
        service.revokeExportFeed(ownerId(jwt), cabinId);
        return ResponseEntity.noContent().build();
    }

    private UUID ownerId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
