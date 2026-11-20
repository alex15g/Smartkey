package com.smartkey.device.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.device.service.OfflineCodeService;

import jakarta.validation.Valid;

//backup codes of a key box for the degraded mode, a box of another owner answers not found
@RestController
@RequestMapping("/api/key-boxes/{keyBoxId}")
public class BackupCodeController {

    private final OfflineCodeService service;

    public BackupCodeController(OfflineCodeService service) {
        this.service = service;
    }

    //the pin is in this answer only, it can not be read again
    @PostMapping("/slots/{slotNumber}/backup-codes")
    public ResponseEntity<CreatedBackupCodeResponse> create(@PathVariable UUID keyBoxId,
                                                            @PathVariable int slotNumber,
                                                            @Valid @RequestBody(required = false) BackupCodeRequest request,
                                                            @AuthenticationPrincipal Jwt jwt) {
        BackupCodeRequest body = request == null ? new BackupCodeRequest(null, null) : request;
        var created = service.createBackup(ownerId(jwt), keyBoxId, slotNumber, body.label(), body.validDays());
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(CreatedBackupCodeResponse.from(created));
    }

    @GetMapping("/backup-codes")
    public List<BackupCodeResponse> list(@PathVariable UUID keyBoxId, @AuthenticationPrincipal Jwt jwt) {
        return service.list(ownerId(jwt), keyBoxId).stream().map(BackupCodeResponse::from).toList();
    }

    @DeleteMapping("/backup-codes/{codeId}")
    public ResponseEntity<Void> revoke(@PathVariable UUID keyBoxId, @PathVariable UUID codeId,
                                       @AuthenticationPrincipal Jwt jwt) {
        service.revoke(ownerId(jwt), keyBoxId, codeId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/backup-codes/{codeId}/review")
    public ResponseEntity<Void> review(@PathVariable UUID keyBoxId, @PathVariable UUID codeId,
                                       @AuthenticationPrincipal Jwt jwt) {
        service.review(ownerId(jwt), keyBoxId, codeId);
        return ResponseEntity.noContent().build();
    }

    //the answer only says the sync was queued, the result is visible in the command history
    @PostMapping("/sync-codes")
    public ResponseEntity<DeviceCommandResponse> sync(@PathVariable UUID keyBoxId, @AuthenticationPrincipal Jwt jwt) {
        var command = service.requestSync(ownerId(jwt), keyBoxId);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(DeviceCommandResponse.from(command));
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
