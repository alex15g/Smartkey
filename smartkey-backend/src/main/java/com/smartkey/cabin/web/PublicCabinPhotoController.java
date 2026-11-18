package com.smartkey.cabin.web;

import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.smartkey.cabin.service.CabinPhotoService;

@RestController
@RequestMapping("/api/public/cabin-images")
public class PublicCabinPhotoController {

    private final CabinPhotoService photos;

    public PublicCabinPhotoController(CabinPhotoService photos) {
        this.photos = photos;
    }

    @GetMapping("/{id}")
    public ResponseEntity<byte[]> get(@PathVariable UUID id) {
        var image = photos.publicImage(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.noCache()).header("X-Content-Type-Options", "nosniff")
                .body(image.content());
    }
}
