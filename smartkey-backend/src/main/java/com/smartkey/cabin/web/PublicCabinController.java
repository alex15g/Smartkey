package com.smartkey.cabin.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.cabin.service.PublicAvailabilityView;
import com.smartkey.cabin.service.PublicCabinService;
import com.smartkey.cabin.service.PublicCabinView;

@RestController
@RequestMapping("/api/public/properties/{slug}")
public class PublicCabinController {

    private final PublicCabinService cabins;

    public PublicCabinController(PublicCabinService cabins) {
        this.cabins = cabins;
    }

    @GetMapping("/cabins")
    public List<PublicCabinView> list(@PathVariable String slug) {
        return cabins.list(slug);
    }

    @GetMapping("/cabins/{cabinId}")
    public PublicCabinView get(@PathVariable String slug, @PathVariable UUID cabinId) {
        return cabins.get(slug, cabinId);
    }

    @GetMapping("/cabins/{cabinId}/availability")
    public PublicAvailabilityView availability(@PathVariable String slug, @PathVariable UUID cabinId,
            @RequestParam LocalDate from, @RequestParam LocalDate to) {
        return cabins.availability(slug, cabinId, from, to);
    }

    @GetMapping("/search")
    public List<PublicCabinView> search(@PathVariable String slug, @RequestParam LocalDate checkIn,
            @RequestParam LocalDate checkOut, @RequestParam int guests) {
        return cabins.search(slug, checkIn, checkOut, guests);
    }
}
