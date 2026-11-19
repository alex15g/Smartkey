package com.smartkey.device.web;

import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.device.service.CredentialBrokerException;
import com.smartkey.device.service.DeviceCredentialService;
import com.smartkey.device.service.DeviceCredentialService.CredentialState;
import com.smartkey.owner.OwnerAuditService;

//mqtt account of one key box: state, issue or rotate (password shown once), revoke
@RestController
@RequestMapping("/api/key-boxes/{keyBoxId}/mqtt-credentials")
public class KeyBoxCredentialController {

    private final DeviceCredentialService credentials;
    private final OwnerAuditService audit;

    public KeyBoxCredentialController(DeviceCredentialService credentials, OwnerAuditService audit) {
        this.credentials = credentials;
        this.audit = audit;
    }

    @GetMapping
    public CredentialState state(@PathVariable UUID keyBoxId, @AuthenticationPrincipal Jwt jwt) {
        return credentials.requireState(ownerId(jwt), keyBoxId);
    }

    @PostMapping
    public ResponseEntity<MqttCredentialsResponse> issue(@PathVariable UUID keyBoxId, @AuthenticationPrincipal Jwt jwt) {
        var issued = credentials.issue(ownerId(jwt), keyBoxId);
        audit.record(ownerId(jwt), "MQTT_CREDENTIALS_ISSUED", "KEY_BOX", keyBoxId, "version=" + issued.version());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MqttCredentialsResponse.from(issued));
    }

    @DeleteMapping
    public ResponseEntity<Void> revoke(@PathVariable UUID keyBoxId, @AuthenticationPrincipal Jwt jwt) {
        credentials.revoke(ownerId(jwt), keyBoxId);
        audit.record(ownerId(jwt), "MQTT_CREDENTIALS_REVOKED", "KEY_BOX", keyBoxId, null);
        return ResponseEntity.noContent().build();
    }

    //the change was not confirmed, the previous credentials stay valid and the call can be repeated
    @ExceptionHandler(CredentialBrokerException.class)
    ResponseEntity<ProblemDetail> brokerUnavailable(CredentialBrokerException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "the mqtt broker did not confirm the change (" + ex.category() + "), try again");
        problem.setTitle("mqtt broker unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(problem);
    }

    private UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
