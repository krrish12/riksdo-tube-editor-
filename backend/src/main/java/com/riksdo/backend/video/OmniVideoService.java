package com.riksdo.backend.video;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OmniVideoService {
    private static final Logger log = LoggerFactory.getLogger(OmniVideoService.class);

    private final RestClient client;
    private final String apiKey;
    private final String model;

    public OmniVideoService(
        @Value("${riksdo.gemini.base-url}") String baseUrl,
        @Value("${riksdo.gemini.api-key}") String apiKey,
        @Value("${riksdo.omni.model}") String model
    ) {
        this.client = RestClient.builder().baseUrl(baseUrl).build();
        this.apiKey = apiKey;
        this.model = model;
    }

    public Map<String, Object> start(VideoGenerationRequest request) {
        requireApiKey();
        int duration = request.durationSeconds() == null ? 8 : request.durationSeconds();
        if (duration < 3 || duration > 15) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Gemini Omni video clips must be between 3 and 15 seconds.");
        }
        String ratio = request.aspectRatio() == null ? "9:16" : request.aspectRatio();
        if (!List.of("9:16", "16:9").contains(ratio)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Gemini Omni supports 9:16 or 16:9 video aspect ratios.");
        }

        List<Map<String, Object>> inputs = new ArrayList<>();
        boolean hasImage = request.imageBase64() != null && !request.imageBase64().isBlank();
        if (hasImage) {
            if (request.imageBase64().length() > 12_000_000) {
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Selected image is too large. Choose an image under 8 MB.");
            }
            String mime = request.imageMimeType() == null ? "image/jpeg" : request.imageMimeType();
            if (!List.of("image/jpeg", "image/png", "image/webp").contains(mime)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Image must be JPEG, PNG or WebP.");
            }
            inputs.add(Map.of("type", "image", "data", request.imageBase64(), "mime_type", mime));
        }
        inputs.add(Map.of("type", "text", "text", request.prompt()));

        Map<String, Object> body = Map.of(
            "model", model,
            "input", inputs,
            "background", true,
            "store", true,
            "stream", false,
            "generation_config", Map.of(
                "video_config", Map.of(
                    "task", hasImage ? "image_to_video" : "text_to_video"
                )
            ),
            "response_format", Map.of(
                "type", "video",
                "duration", duration + "s",
                "resolution", "720p",
                "aspect_ratio", ratio
            )
        );

        try {
            Map response = client.post().uri("/interactions")
                .header("x-goog-api-key", apiKey)
                .body(body)
                .retrieve().body(Map.class);
            if (response == null || response.get("id") == null) {
                throw new IllegalStateException("Gemini did not return an interaction ID.");
            }
            return Map.of(
                "interactionId", response.get("id"),
                "status", response.getOrDefault("status", "in_progress"),
                "model", model,
                "message", "Video generation submitted. Check status while Gemini renders."
            );
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            log.error("Gemini video request rejected: HTTP {}, response body: {}",
                ex.getStatusCode().value(), ex.getResponseBodyAsString());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Gemini video provider rejected the request (HTTP "
                    + ex.getStatusCode().value() + "). Check Render logs for provider details.");
        } catch (Exception ex) {
            log.error("Gemini video request failed before an interaction was created.", ex);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Gemini video provider request failed. Check Render logs for details.");
        }
    }

    public Map<String, Object> status(String interactionId) {
        Map response = getInteraction(interactionId);
        String state = String.valueOf(response.getOrDefault("status", "in_progress"));
        if ("failed".equalsIgnoreCase(state) || "cancelled".equalsIgnoreCase(state)) {
            Object errors = response.get("errors");
            return Map.of("status", "FAILED", "error",
                errors == null ? "Gemini video generation failed." : errors);
        }
        if ("completed".equalsIgnoreCase(state)) {
            if (findVideoData(response) == null) {
                return Map.of("status", "FAILED", "error",
                    "Gemini completed the interaction but did not return an inline MP4 video.");
            }
            return Map.of("status", "SUCCEEDED", "downloadReady", true,
                "message", "Your video is ready to download.");
        }
        return Map.of("status", "PROCESSING", "interactionId", interactionId,
            "message", "Gemini is rendering your video.");
    }

    public byte[] download(String interactionId) {
        Map response = getInteraction(interactionId);
        String state = String.valueOf(response.getOrDefault("status", ""));
        if (!"completed".equalsIgnoreCase(state)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Video generation is not complete yet. Check status and try again.");
        }
        String encoded = findVideoData(response);
        if (encoded == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Gemini completed the interaction without returning inline video data.");
        }
        try {
            return Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Gemini returned invalid MP4 data.");
        }
    }

    private Map getInteraction(String interactionId) {
        requireApiKey();
        if (interactionId == null || !interactionId.matches("[A-Za-z0-9_-]{5,300}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid interaction ID.");
        }
        try {
            Map response = client.get().uri("/interactions/" + interactionId)
                .header("x-goog-api-key", apiKey)
                .retrieve().body(Map.class);
            if (response == null) throw new IllegalStateException("Empty Gemini interaction response.");
            return response;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Could not retrieve Gemini video interaction status.", ex);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Could not retrieve Gemini video status. Check Render logs for details.");
        }
    }

    private String findVideoData(Object node) {
        if (node instanceof Map<?, ?> map) {
            if ("video".equals(map.get("type")) && map.get("data") instanceof String data) return data;
            for (Object value : map.values()) {
                String found = findVideoData(value);
                if (found != null) return found;
            }
        } else if (node instanceof Iterable<?> items) {
            for (Object item : items) {
                String found = findVideoData(item);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void requireApiKey() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Gemini video generation is not configured. Set GEMINI_API_KEY on the backend.");
        }
    }
}
