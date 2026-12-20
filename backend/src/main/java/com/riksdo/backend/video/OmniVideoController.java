package com.riksdo.backend.video;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/videos/omni")
public class OmniVideoController {
    private final OmniVideoService service;

    public OmniVideoController(OmniVideoService service) {
        this.service = service;
    }

    @PostMapping("/generate")
    public Map<String, Object> generate(@RequestBody Map<String, Object> body) {
        String prompt = stringValue(body.get("prompt"));
        String imageBase64 = stringValue(body.get("imageBase64"));
        String mimeType = stringValue(body.get("imageMimeType"));
        int duration = integerValue(body.get("durationSeconds"), 8);
        String aspectRatio = stringValue(body.getOrDefault("aspectRatio", "9:16"));
        String resolution = stringValue(body.getOrDefault("resolution", "720p"));
        if (body.get("durationSeconds") != null && duration == Integer.MIN_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "durationSeconds must be an integer.");
        }
        return service.generate(prompt, imageBase64, mimeType, duration, aspectRatio, resolution);
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static int integerValue(Object value, int fallback) {
        if (value == null) return fallback;
        if (value instanceof Number number) return number.intValue();
        try { return Integer.parseInt(String.valueOf(value)); }
        catch (NumberFormatException ignored) { return Integer.MIN_VALUE; }
    }
}
