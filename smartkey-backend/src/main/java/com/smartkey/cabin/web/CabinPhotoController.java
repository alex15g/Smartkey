package com.smartkey.cabin.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.smartkey.cabin.service.CabinPhotoService;
import com.smartkey.cabin.service.CabinPhotoView;

@RestController
@RequestMapping("/api/cabins/{cabinId}/images")
public class CabinPhotoController {

    private final CabinPhotoService photos;

    public CabinPhotoController(CabinPhotoService photos) {
        this.photos = photos;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CabinPhotoView> upload(@PathVariable UUID cabinId, @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).body(photos.upload(ownerId(jwt), cabinId, file));
    }

    @GetMapping
    public List<CabinPhotoView> list(@PathVariable UUID cabinId, @AuthenticationPrincipal Jwt jwt) {
        return photos.listForOwner(ownerId(jwt), cabinId);
    }

    @GetMapping("/{photoId}")
    public ResponseEntity<byte[]> get(@PathVariable UUID cabinId, @PathVariable UUID photoId,
                                      @AuthenticationPrincipal Jwt jwt) {
        var image = photos.ownerImage(ownerId(jwt), cabinId, photoId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
                .body(image.content());
    }

    @PutMapping("/order")
    public List<CabinPhotoView> reorder(@PathVariable UUID cabinId, @Valid @RequestBody PhotoOrderRequest request,
                                        @AuthenticationPrincipal Jwt jwt) {
        return photos.reorder(ownerId(jwt), cabinId, request.photoIds());
    }

    @DeleteMapping("/{photoId}")
    public ResponseEntity<Void> delete(@PathVariable UUID cabinId, @PathVariable UUID photoId,
                                       @AuthenticationPrincipal Jwt jwt) {
        photos.delete(ownerId(jwt), cabinId, photoId);
        return ResponseEntity.noContent().build();
    }

    private UUID ownerId(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }

    public record PhotoOrderRequest(@NotNull @Size(max = 100) List<@NotNull UUID> photoIds) { }
}
