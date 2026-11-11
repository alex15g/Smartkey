package com.smartkey.cabin.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.service.CabinService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/cabins")
public class CabinController {

    private final CabinService service;

    public CabinController(CabinService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CabinResponse> create(@Valid @RequestBody CabinRequest request) {
        Cabin created = service.create(request.name(), request.description(), request.capacity());
        return ResponseEntity.created(URI.create("/api/cabins/" + created.getId()))
                .body(CabinResponse.from(created));
    }

    @GetMapping
    public List<CabinResponse> list() {
        return service.findAll().stream().map(CabinResponse::from).toList();
    }

    @GetMapping("/{id}")
    public CabinResponse get(@PathVariable UUID id) {
        return CabinResponse.from(service.getById(id));
    }

    @PostMapping("/{id}/deactivate")
    public CabinResponse deactivate(@PathVariable UUID id) {
        return CabinResponse.from(service.deactivate(id));
    }
}
