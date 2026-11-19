package com.smartkey.owner;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.smartkey.cabin.service.CabinPhotoService.ImageContent;

import jakarta.validation.Valid;

//owner routes live under /api/cleaning and /api/cabins, staff routes under /api/staff
@RestController
public class CleaningChecklistController {

    private final CleaningChecklistService checklist;

    public CleaningChecklistController(CleaningChecklistService checklist) {
        this.checklist = checklist;
    }

    @GetMapping("/api/cabins/{cabinId}/checklist")
    public Map<String, Object> template(@PathVariable UUID cabinId, @AuthenticationPrincipal Jwt jwt) {
        return checklist.template(userId(jwt), cabinId);
    }

    @PutMapping("/api/cabins/{cabinId}/checklist")
    public Map<String, Object> saveTemplate(@PathVariable UUID cabinId, @Valid @RequestBody ChecklistTemplateRequest request,
                                            @AuthenticationPrincipal Jwt jwt) {
        return checklist.saveTemplate(userId(jwt), cabinId, request);
    }

    @GetMapping("/api/cleaning/tasks/{taskId}/checklist")
    public List<Map<String, Object>> ownerItems(@PathVariable UUID taskId, @AuthenticationPrincipal Jwt jwt) {
        return checklist.items(userId(jwt), false, taskId);
    }

    @PatchMapping("/api/cleaning/tasks/{taskId}/checklist/{itemId}")
    public List<Map<String, Object>> ownerSetItem(@PathVariable UUID taskId, @PathVariable UUID itemId,
                                                  @Valid @RequestBody ChecklistItemUpdate request,
                                                  @AuthenticationPrincipal Jwt jwt) {
        return checklist.setItem(userId(jwt), false, taskId, itemId, request.done());
    }

    @GetMapping("/api/cleaning/tasks/{taskId}/photos")
    public List<Map<String, Object>> ownerPhotos(@PathVariable UUID taskId, @AuthenticationPrincipal Jwt jwt) {
        return checklist.photos(userId(jwt), false, taskId);
    }

    @PostMapping(value = "/api/cleaning/tasks/{taskId}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> ownerUpload(@PathVariable UUID taskId, @RequestParam("file") MultipartFile file,
                                                           @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).body(checklist.uploadPhoto(userId(jwt), false, taskId, file));
    }

    @GetMapping("/api/cleaning/tasks/{taskId}/photos/{photoId}")
    public ResponseEntity<byte[]> ownerPhoto(@PathVariable UUID taskId, @PathVariable UUID photoId,
                                             @AuthenticationPrincipal Jwt jwt) {
        return image(checklist.photo(userId(jwt), false, taskId, photoId));
    }

    @DeleteMapping("/api/cleaning/tasks/{taskId}/photos/{photoId}")
    public ResponseEntity<Void> ownerDeletePhoto(@PathVariable UUID taskId, @PathVariable UUID photoId,
                                                 @AuthenticationPrincipal Jwt jwt) {
        checklist.deletePhoto(userId(jwt), taskId, photoId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/staff/cleaning/tasks/{taskId}/checklist")
    public List<Map<String, Object>> staffItems(@PathVariable UUID taskId, @AuthenticationPrincipal Jwt jwt) {
        return checklist.items(userId(jwt), true, taskId);
    }

    @PatchMapping("/api/staff/cleaning/tasks/{taskId}/checklist/{itemId}")
    public List<Map<String, Object>> staffSetItem(@PathVariable UUID taskId, @PathVariable UUID itemId,
                                                  @Valid @RequestBody ChecklistItemUpdate request,
                                                  @AuthenticationPrincipal Jwt jwt) {
        return checklist.setItem(userId(jwt), true, taskId, itemId, request.done());
    }

    @GetMapping("/api/staff/cleaning/tasks/{taskId}/photos")
    public List<Map<String, Object>> staffPhotos(@PathVariable UUID taskId, @AuthenticationPrincipal Jwt jwt) {
        return checklist.photos(userId(jwt), true, taskId);
    }

    @PostMapping(value = "/api/staff/cleaning/tasks/{taskId}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> staffUpload(@PathVariable UUID taskId, @RequestParam("file") MultipartFile file,
                                                           @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).body(checklist.uploadPhoto(userId(jwt), true, taskId, file));
    }

    @GetMapping("/api/staff/cleaning/tasks/{taskId}/photos/{photoId}")
    public ResponseEntity<byte[]> staffPhoto(@PathVariable UUID taskId, @PathVariable UUID photoId,
                                             @AuthenticationPrincipal Jwt jwt) {
        return image(checklist.photo(userId(jwt), true, taskId, photoId));
    }

    private ResponseEntity<byte[]> image(ImageContent image) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff")
                .body(image.content());
    }

    private UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    public record ChecklistItemUpdate(boolean done) { }
}
