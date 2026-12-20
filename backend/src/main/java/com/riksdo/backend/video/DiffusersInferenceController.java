package com.riksdo.backend.video;

import java.util.Map;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/videos/inference")
public class DiffusersInferenceController {
    private final DiffusersInferenceClient inference;
    public DiffusersInferenceController(DiffusersInferenceClient inference) {
        this.inference = inference;
    }

    @GetMapping("/health")
    public Map<String, String> health() { return inference.health(); }

    @PostMapping(value = "/generate", produces = "video/mp4")
    public ResponseEntity<ByteArrayResource> generate(@RequestBody Map<String, Object> request) {
        byte[] video = inference.generate(request);
        return ResponseEntity.ok()
            .contentType(MediaType.valueOf("video/mp4"))
            .header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"riksdo-diffusers-video.mp4\"")
            .contentLength(video.length)
            .body(new ByteArrayResource(video));
    }
}
