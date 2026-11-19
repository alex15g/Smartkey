package com.smartkey.property.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.property.service.PropertyProfileService;
import com.smartkey.property.service.PublicPropertySummary;
import com.smartkey.property.service.PublicPropertyView;

@RestController
@RequestMapping("/api/public/properties")
public class PublicPropertyController {

    private final PropertyProfileService profiles;

    public PublicPropertyController(PropertyProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public List<PublicPropertySummary> list() {
        return profiles.publicList();
    }

    @GetMapping("/{slug}")
    public PublicPropertyView get(@PathVariable String slug) {
        return profiles.publicProfile(slug);
    }
}
