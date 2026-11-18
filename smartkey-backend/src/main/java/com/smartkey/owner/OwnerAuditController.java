package com.smartkey.owner;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/owner/audit")
public class OwnerAuditController {

    private final OwnerAuditService audit;

    public OwnerAuditController(OwnerAuditService audit) {
        this.audit = audit;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam Instant from, @RequestParam Instant to,
                                          @RequestParam(defaultValue = "100") int limit,
                                          @AuthenticationPrincipal Jwt jwt) {
        return audit.list(UUID.fromString(jwt.getSubject()), from, to, limit);
    }
}
