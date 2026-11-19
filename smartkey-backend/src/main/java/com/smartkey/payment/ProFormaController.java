package com.smartkey.payment;

import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.owner.OwnerAuditService;

@RestController
public class ProFormaController {

    private final ProFormaService proForma;
    private final OwnerAuditService audit;

    public ProFormaController(ProFormaService proForma, OwnerAuditService audit) {
        this.proForma = proForma;
        this.audit = audit;
    }

    @GetMapping("/api/reservations/{reservationId}/pro-forma.pdf")
    public ResponseEntity<byte[]> download(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        UUID ownerId = UUID.fromString(jwt.getSubject());
        byte[] pdf = proForma.generate(ownerId, reservationId);
        audit.record(ownerId, "PRO_FORMA_DOWNLOADED", "RESERVATION", reservationId, "informational pro-forma");
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("proforma-" + reservationId.toString().substring(0, 8) + ".pdf").build().toString())
                .body(pdf);
    }
}
