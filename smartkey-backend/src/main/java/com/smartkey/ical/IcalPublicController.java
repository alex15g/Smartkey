package com.smartkey.ical;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public/ical")
public class IcalPublicController {

    private final IcalService service;

    public IcalPublicController(IcalService service) {
        this.service = service;
    }

    @GetMapping(value = "/{token}.ics", produces = "text/calendar")
    public ResponseEntity<String> publicCalendar(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .contentType(MediaType.parseMediaType("text/calendar; charset=UTF-8"))
                .body(service.publicCalendar(token));
    }
}
