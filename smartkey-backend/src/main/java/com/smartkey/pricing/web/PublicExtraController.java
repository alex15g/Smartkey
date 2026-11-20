package com.smartkey.pricing.web;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.cabin.domain.CabinRepository;
import com.smartkey.pricing.service.ExtraService;
import com.smartkey.pricing.service.ExtraService.PublicExtraView;
import com.smartkey.shared.error.NotFoundException;

//the active extras a guest can add to a booking of this cabin
@RestController
@RequestMapping("/api/public/cabins/{cabinId}/extras")
public class PublicExtraController {

    private final ExtraService service;
    private final CabinRepository cabins;

    public PublicExtraController(ExtraService service, CabinRepository cabins) {
        this.service = service;
        this.cabins = cabins;
    }

    @GetMapping
    public List<PublicExtraView> list(@PathVariable UUID cabinId) {
        cabins.findPublicById(cabinId).orElseThrow(() -> new NotFoundException("cabin not found"));
        return service.availableForCabin(cabinId);
    }
}
