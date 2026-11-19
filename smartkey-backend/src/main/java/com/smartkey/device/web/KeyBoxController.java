package com.smartkey.device.web;

import java.util.List;
import java.util.UUID;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.device.service.CredentialBrokerException;
import com.smartkey.device.service.DeviceCredentialService;
import com.smartkey.device.service.KeyBoxService;
import com.smartkey.owner.OwnerAuditService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/key-boxes")
public class KeyBoxController {

    private static final Logger log = LoggerFactory.getLogger(KeyBoxController.class);

    private final KeyBoxService service;
    private final DeviceCredentialService credentials;
    private final OwnerAuditService audit;

    public KeyBoxController(KeyBoxService service, DeviceCredentialService credentials, OwnerAuditService audit) {
        this.service = service;
        this.credentials = credentials;
        this.audit = audit;
    }

    //the box is committed first, then its broker account is created
    //if the broker does not answer the box stays registered with a PENDING account that can be issued again
    @PostMapping
    public ResponseEntity<KeyBoxResponse> register(@Valid @RequestBody KeyBoxRequest request,
                                                   @AuthenticationPrincipal Jwt jwt) {
        var view = service.register(ownerId(jwt), request.deviceId(), request.name());
        MqttCredentialsResponse issued = null;
        if (credentials.isProvisioningEnabled()) {
            try {
                var credential = credentials.issue(ownerId(jwt), view.box().getId());
                audit.record(ownerId(jwt), "MQTT_CREDENTIALS_ISSUED", "KEY_BOX", view.box().getId(),
                        "version=" + credential.version());
                issued = MqttCredentialsResponse.from(credential);
            } catch (CredentialBrokerException ex) {
                log.warn("key box {} registered, its mqtt account is still pending ({})", view.box().getId(), ex.category());
            }
        }
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(KeyBoxResponse.withCredentials(view, issued));
    }

    @GetMapping
    public List<KeyBoxResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(ownerId(jwt)).stream().map(KeyBoxResponse::from).toList();
    }

    @PostMapping("/{keyBoxId}/slots")
    public ResponseEntity<KeyBoxResponse> assignCabin(@PathVariable UUID keyBoxId,
                                                      @Valid @RequestBody SlotRequest request,
                                                      @AuthenticationPrincipal Jwt jwt) {
        var view = service.assignCabin(ownerId(jwt), keyBoxId, request.slotNumber(), request.cabinId());
        return ResponseEntity.status(201).body(KeyBoxResponse.from(view));
    }

    //the answer only says the command was queued, the result is visible in the command history
    @PostMapping("/{keyBoxId}/slots/{slotNumber}/unlock")
    public ResponseEntity<DeviceCommandResponse> remoteUnlock(@PathVariable UUID keyBoxId,
                                                              @PathVariable int slotNumber,
                                                              @Valid @RequestBody RemoteUnlockRequest request,
                                                              @AuthenticationPrincipal Jwt jwt) {
        var command = service.remoteUnlock(ownerId(jwt), keyBoxId, slotNumber, request.reason());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(DeviceCommandResponse.from(command));
    }

    @GetMapping("/{keyBoxId}/events")
    public List<DeviceEventResponse> events(@PathVariable UUID keyBoxId,
                                            @RequestParam(defaultValue = "50") int limit,
                                            @RequestParam(required = false) Instant beforeAt,
                                            @RequestParam(required = false) UUID beforeId,
                                            @AuthenticationPrincipal Jwt jwt) {
        return service.events(ownerId(jwt), keyBoxId, limit, beforeAt, beforeId, false)
                .stream().map(DeviceEventResponse::from).toList();
    }

    @GetMapping("/{keyBoxId}/alerts")
    public List<DeviceEventResponse> alerts(@PathVariable UUID keyBoxId,
                                            @RequestParam(defaultValue = "50") int limit,
                                            @RequestParam(required = false) Instant beforeAt,
                                            @RequestParam(required = false) UUID beforeId,
                                            @AuthenticationPrincipal Jwt jwt) {
        return service.events(ownerId(jwt), keyBoxId, limit, beforeAt, beforeId, true)
                .stream().map(DeviceEventResponse::from).toList();
    }

    @GetMapping("/{keyBoxId}/commands")
    public List<DeviceCommandResponse> commands(@PathVariable UUID keyBoxId,
                                                @RequestParam(defaultValue = "50") int limit,
                                                @AuthenticationPrincipal Jwt jwt) {
        return service.commands(ownerId(jwt), keyBoxId, limit).stream().map(DeviceCommandResponse::from).toList();
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
