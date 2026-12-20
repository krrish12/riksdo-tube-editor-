package com.riksdo.backend.video;

import java.nio.file.Path;
import java.util.Map;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/videos/storyboard-render")
public class StoryboardRenderController {
    private final StoryboardRenderService service;
    public StoryboardRenderController(StoryboardRenderService service) { this.service = service; }

    // Lightweight preflight endpoint lets the Android client wake a sleeping Render instance
    // before submitting a render job. It does not contact the image provider.
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "storyboard-render");
    }

    @PostMapping
    public StoryboardRenderService.JobView submit(@RequestBody Map<String, Object> body) {
        Object storyboard = body.get("storyboard");
        if (!(storyboard instanceof Map<?, ?> map)) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "A storyboard object is required.");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> typed = (Map<String, Object>) map;
        return service.submit(typed,
            String.valueOf(body.getOrDefault("aspectRatio", "9:16")),
            String.valueOf(body.getOrDefault("language", "English")),
            body.get("musicBase64") == null ? null : String.valueOf(body.get("musicBase64")));
    }

    @GetMapping("/{jobId}")
    public StoryboardRenderService.JobView status(@PathVariable String jobId) {
        return service.status(jobId);
    }

    @GetMapping("/{jobId}/scenes/{sceneIndex}/preview")
    public ResponseEntity<FileSystemResource> scenePreview(@PathVariable String jobId, @PathVariable int sceneIndex) {
        Path file = service.scenePreview(jobId, sceneIndex);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(new FileSystemResource(file));
    }

    @GetMapping("/{jobId}/download")
    public ResponseEntity<FileSystemResource> download(@PathVariable String jobId) {
        Path file = service.output(jobId);
        return ResponseEntity.ok()
            .contentType(MediaType.valueOf("video/mp4"))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"riksdo-video.mp4\"")
            .body(new FileSystemResource(file));
    }
}
