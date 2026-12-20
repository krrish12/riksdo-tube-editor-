package com.riksdo.backend.video;

import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/v1/videos/fomm")
public class FommAnimationController {
    private final String workerUrl;
    private final String workerToken;
    private final RestClient client;

    public FommAnimationController(
        @Value("${riksdo.fomm.worker-url:}") String workerUrl,
        @Value("${riksdo.fomm.worker-token:}") String workerToken
    ) {
        this.workerUrl = workerUrl == null ? "" : workerUrl.trim();
        this.workerToken = workerToken == null ? "" : workerToken.trim();
        var factory = new org.springframework.http.client.JdkClientHttpRequestFactory(
            java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build());
        factory.setReadTimeout(Duration.ofMinutes(10));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    @PostMapping(value = "/animate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<byte[]> animate(
        @RequestPart("source_image") MultipartFile sourceImage,
        @RequestPart("driving_video") MultipartFile drivingVideo
    ) {
        if (workerUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "FOMM GPU worker is not configured. Set FOMM_WORKER_URL on the backend.");
        }
        if (sourceImage.isEmpty() || drivingVideo.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "A source image and a driving video are both required.");
        }
        if (sourceImage.getSize() > 25L * 1024 * 1024 || drivingVideo.getSize() > 25L * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Each upload must be 25 MB or smaller.");
        }
        try {
            MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
            parts.add("source_image", resource(sourceImage));
            parts.add("driving_video", resource(drivingVideo));
            var request = client.post().uri(workerUrl.replaceAll("/+$", "") + "/animate")
                .contentType(MediaType.MULTIPART_FORM_DATA);
            if (!workerToken.isBlank()) request.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken);
            byte[] video = request.body(parts).retrieve().body(byte[].class);
            if (video == null || video.length == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "FOMM worker returned an empty video.");
            }
            return ResponseEntity.ok().contentType(MediaType.valueOf("video/mp4"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"riksdo-animated-scene.mp4\"")
                .body(video);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "FOMM worker request failed: " + ex.getMessage(), ex);
        }
    }

    private static ByteArrayResource resource(MultipartFile file) throws java.io.IOException {
        byte[] bytes = file.getBytes();
        String name = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename();
        return new ByteArrayResource(bytes) {
            @Override public String getFilename() { return name; }
        };
    }

    @org.springframework.web.bind.annotation.GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", workerUrl.isBlank() ? "not_configured" : "configured",
            "service", "fomm-proxy");
    }
}
