package com.riksdo.backend.video;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/videos")
public class VideoController {
    private final OmniVideoService videoService;
    public VideoController(OmniVideoService videoService) { this.videoService = videoService; }

    @PostMapping("/generate")
    public Map<String, Object> generate(@Valid @RequestBody VideoGenerationRequest request) {
        return videoService.start(request);
    }

    @GetMapping("/operations")
    public Map<String, Object> status(@RequestParam String name) {
        return videoService.status(name);
    }

    @GetMapping(value = "/download", produces = "video/mp4")
    public ResponseEntity<byte[]> download(@RequestParam String interactionId) {
        byte[] video = videoService.download(interactionId);
        return ResponseEntity.ok()
            .contentType(MediaType.valueOf("video/mp4"))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename("riksdo-generated.mp4").build().toString())
            .body(video);
    }
}
