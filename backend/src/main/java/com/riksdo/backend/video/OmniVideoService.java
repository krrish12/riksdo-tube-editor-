package com.riksdo.backend.video;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OmniVideoService {
    private static final Pattern FILE_ID = Pattern.compile("/files/([A-Za-z0-9-]+)");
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
        if (duration < 5 || duration > 15) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Gemini Omni video clips must be between 5 and 15 seconds.");
        }
        String ratio = request.aspectRatio() == null ? "9:16" : request.aspectRatio();
        if (!List.of("9:16", "16:9").contains(ratio)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Video aspect ratio must be 9:16 or 16:9.");
        }

        List<Map<String, Object>> inputs = new ArrayList<>();
        if (request.imageBase64() != null && !request.imageBase64().isBlank()) {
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
            "response_format", Map.of(
                "type", "video",
                "duration", duration + "s",
                "resolution", "720p",
                "aspect_ratio", ratio,
                "delivery", "uri"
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
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Gemini video generation request failed: " + ex.getMessage());
        }
    }

    public Map<String, Object> status(String interactionId) {
        requireApiKey();
        if (interactionId == null || !interactionId.matches("[A-Za-z0-9_-]{5,300}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid interaction ID.");
        }
        try {
            Map response = client.get().uri("/interactions/" + interactionId)
                .header("x-goog-api-key", apiKey)
                .retrieve().body(Map.class);
            if (response == null) throw new IllegalStateException("Empty Gemini interaction response.");

            String state = String.valueOf(response.getOrDefault("status", "in_progress"));
            if ("failed".equalsIgnoreCase(state) || "cancelled".equalsIgnoreCase(state)) {
                Object errors = response.get("errors");
                return Map.of("status", "FAILED", "error",
                    errors == null ? "Gemini video generation failed." : errors);
            }
            String fileId = findVideoFileId(response);
            if (fileId != null) {
                Map file = client.get().uri("/files/" + fileId)
                    .header("x-goog-api-key", apiKey)
                    .retrieve().body(Map.class);
                String fileState = file == null ? "" : String.valueOf(file.get("state"));
                if ("ACTIVE".equalsIgnoreCase(fileState)) {
                    return Map.of("status", "SUCCEEDED", "fileId", fileId,
                        "videoDownloadPath", "/api/v1/videos/download?fileId=" + fileId);
                }
                if ("FAILED".equalsIgnoreCase(fileState)) {
                    return Map.of("status", "FAILED", "error", "Gemini video file processing failed.");
                }
                return Map.of("status", "PROCESSING", "interactionId", interactionId,
                    "message", "Video render finished; the MP4 file is still being prepared.");
            }
            return Map.of("status", state.toUpperCase(), "interactionId", interactionId);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Could not retrieve Gemini video status: " + ex.getMessage());
        }
    }

    public byte[] download(String fileId) {
        requireApiKey();
        if (fileId == null || !fileId.matches("[A-Za-z0-9-]{5,80}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid video file ID.");
        }
        try {
            byte[] bytes = client.get().uri("/files/" + fileId + ":download?alt=media")
                .header("x-goog-api-key", apiKey)
                .retrieve().body(byte[].class);
            if (bytes == null || bytes.length == 0) {
                throw new IllegalStateException("Gemini returned an empty video file.");
            }
            return bytes;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Could not download generated video: " + ex.getMessage());
        }
    }

    private String findVideoFileId(Object node) {
        if (node instanceof Map<?, ?> map) {
            if ("video".equals(map.get("type")) && map.get("uri") instanceof String uri) {
                Matcher matcher = FILE_ID.matcher(uri);
                if (matcher.find()) return matcher.group(1);
            }
            for (Object value : map.values()) {
                String found = findVideoFileId(value);
                if (found != null) return found;
            }
        } else if (node instanceof Iterable<?> items) {
            for (Object item : items) {
                String found = findVideoFileId(item);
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
