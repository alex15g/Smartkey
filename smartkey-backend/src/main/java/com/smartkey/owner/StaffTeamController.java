package com.smartkey.owner;

import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/owner/team")
public class StaffTeamController {

    private final StaffInviteService staff;

    public StaffTeamController(StaffInviteService staff) {
        this.staff = staff;
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal Jwt jwt) {
        return staff.list(ownerId(jwt));
    }

    @PostMapping("/invitations")
    public Map<String, Object> invite(@Valid @RequestBody StaffInviteRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        return staff.invite(ownerId(jwt), request);
    }

    @DeleteMapping("/grants/{grantId}")
    public void revoke(@PathVariable UUID grantId, @AuthenticationPrincipal Jwt jwt) {
        staff.revokeGrant(ownerId(jwt), grantId);
    }

    @DeleteMapping("/invitations/{invitationId}")
    public void revokeInvitation(@PathVariable UUID invitationId, @AuthenticationPrincipal Jwt jwt) {
        staff.revokeInvitation(ownerId(jwt), invitationId);
    }

    private UUID ownerId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
