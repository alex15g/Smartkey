package com.smartkey.owner;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
public class StaffInviteAcceptanceController {

    private final StaffInviteService staff;

    public StaffInviteAcceptanceController(StaffInviteService staff) {
        this.staff = staff;
    }

    @GetMapping("/api/public/staff-invitations/{token}")
    public ResponseEntity<Map<String, Object>> information(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer").body(staff.inviteInfo(token));
    }

    @PostMapping("/api/public/staff-invitations/{token}/accept")
    public ResponseEntity<Void> accept(@PathVariable String token,
                                       @Valid @RequestBody AcceptStaffInviteRequest request) {
        staff.accept(token, request.password());
        return ResponseEntity.noContent().build();
    }
}
