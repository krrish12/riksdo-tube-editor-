package com.riksdo.backend.video;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OmniVideoService {
    private final RestClient client;
    private final String apiKey;
    private final String model;

    public OmniVideoService(
        @Value("${riksdo.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}") String baseUrl,
        @Value("${riksdo.gemini.api-key:}") String apiKey,
        @Value("${riksdo.omni.model:gemini-omni-1.2-flash}") String model
    ) {
        var http = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMinutes(5));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.apiKey = apiKey;
        this.model = model;
    }

    public Map<String, Object> generate(String prompt, String imageBase64, String imageMimeType,
                                        int durationSeconds, String aspectRatio, String resolution) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Gemini is not configured. Set GEMINI_API_KEY on the backend.");
        }
        if (prompt == null || prompt.isBlank() || prompt.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Enter a video prompt between 1 and 2000 characters.");
        }
        if (durationSeconds < 3 || durationSeconds > 15) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Gemini Omni clips must be between 3 and 15 seconds.");
        }
        if (!"9:16".equals(aspectRatio) && !"16:9".equals(aspectRatio)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Aspect ratio must be 9:16 or 16:9.");
        }
        String outputResolution = resolution == null || resolution.isBlank() ? "720p" : resolution;
        if (!List.of("360p", "720p", "1080p", "4k").contains(outputResolution)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Resolution must be 360p, 720p, 1080p or 4k.");
        }

        List<Map<String, Object>> input = new ArrayList<>();
        boolean imageMode = imageBase64 != null && !imageBase64.isBlank();
        if (imageMode) {
            if (imageBase64.length() > 14_000_000) {
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Reference image must be 10 MB or smaller.");
            }
            String mime = imageMimeType == null ? "image/jpeg" : imageMimeType;
            if (!List.of("image/jpeg", "image/png", "image/webp").contains(mime)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Reference image must be JPEG, PNG or WebP.");
            }
            input.add(Map.of("type", "image", "data", imageBase64, "mime_type", mime));
        }
        input.add(Map.of("type", "text", "text", prompt));

        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", model);
        requestBody.put("store", false);
        requestBody.put("input", input);
        requestBody.put("response_format", Map.of(
            "type", "video",
            "delivery", "inline",
            "duration", durationSeconds + "s",
            "resolution", outputResolution,
            "aspect_ratio", aspectRatio
        ));
        requestBody.put("generation_config", Map.of(
            "video_config", Map.of("task", imageMode ? "image_to_video" : "text_to_video")
        ));

        try {
            Map<?, ?> response = client.post()
                .uri("/interactions")
                .header("x-goog-api-key", apiKey)
                .body(requestBody)
                .retrieve()
                .body(Map.class);
            String videoBase64 = extractVideo(response);
            if (videoBase64 == null || videoBase64.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Gemini Omni completed without returning an inline MP4. Try 720p or a shorter clip.");
            }
            Map<String, Object> result = new HashMap<>();
            result.put("model", model);
            result.put("mimeType", "video/mp4");
            result.put("videoBase64", videoBase64);
            result.put("durationSeconds", durationSeconds);
            result.put("aspectRatio", aspectRatio);
            return result;
        } catch (RestClientResponseException ex) {
            String detail = ex.getResponseBodyAsString();
            if (detail == null) detail = "";
            detail = detail.replaceAll("\\s+", " ");
            if (detail.length() > 600) detail = detail.substring(0, 600);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Gemini Omni returned HTTP " + ex.getStatusCode().value() + ": " + detail);
        }
    }

    private String extractVideo(Map<?, ?> response) {
        if (response == null) return null;
        Object stepsValue = response.get("steps");
        if (!(stepsValue instanceof List<?> steps)) return null;
        for (Object stepValue : steps) {
            if (!(stepValue instanceof Map<?, ?> step)) continue;
            if (!"model_output".equals(String.valueOf(step.get("type")))) continue;
            Object contentValue = step.get("content");
            if (!(contentValue instanceof List<?> content)) continue;
            for (Object itemValue : content) {
                if (!(itemValue instanceof Map<?, ?> item)) continue;
                if ("video".equals(String.valueOf(item.get("type")))) {
                    Object data = item.get("data");
                    if (data != null) return String.valueOf(data);
                }
            }
        }
        return null;
    }
}
