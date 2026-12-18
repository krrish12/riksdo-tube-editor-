package com.riksdo.backend.video;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
public class VeoService {
    private final RestClient client;
    private final String apiKey;
    private final String model;

    public VeoService(
        @Value("${riksdo.veo.base-url}") String baseUrl,
        @Value("${riksdo.veo.api-key}") String apiKey,
        @Value("${riksdo.veo.model}") String model
    ) {
        this.client = RestClient.builder().baseUrl(baseUrl).build();
        this.apiKey = apiKey;
        this.model = model;
    }

    public Map<String, Object> start(VideoGenerationRequest request) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Veo is not configured. Set VEO_API_KEY (or GEMINI_API_KEY) on the backend.");
        }
        Map<String, Object> instance = Map.of("prompt", request.prompt());
        Map<String, Object> parameters = Map.of(
            "aspectRatio", request.aspectRatio() == null ? "9:16" : request.aspectRatio(),
            "durationSeconds", request.durationSeconds() == null ? 8 : request.durationSeconds(),
            "sampleCount", 1
        );
        try {
            Map response = client.post()
                .uri("/models/" + model + ":predictLongRunning")
                .header("x-goog-api-key", apiKey)
                .body(Map.of("instances", new Object[]{instance}, "parameters", parameters))
                .retrieve().body(Map.class);
            if (response == null || response.get("name") == null) {
                throw new IllegalStateException("Veo did not return an operation name.");
            }
            return Map.of("operationName", response.get("name"), "model", model,
                "status", "PROCESSING",
                "message", "Video generation started. Poll the operation until it completes.");
        } catch (Exception ex) {
            if (ex instanceof ResponseStatusException rse) throw rse;
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Veo video generation request failed: " + ex.getMessage());
        }
    }

    public Map<String, Object> status(String operationName) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Veo API key is not configured.");
        }
        if (operationName == null || !operationName.matches("[A-Za-z0-9._:/-]{1,500}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid operation name.");
        }
        try {
            Map response = client.get().uri("/" + operationName)
                .header("x-goog-api-key", apiKey).retrieve().body(Map.class);
            if (response == null) throw new IllegalStateException("Empty Veo operation response.");
            Object done = response.get("done");
            if (Boolean.TRUE.equals(done)) {
                if (response.get("error") != null) {
                    return Map.of("status", "FAILED", "error", response.get("error"));
                }
                Object result = response.get("response");
                return Map.of("status", "SUCCEEDED", "result", result == null ? Map.of() : result);
            }
            return Map.of("status", "PROCESSING", "operationName", operationName);
        } catch (Exception ex) {
            if (ex instanceof ResponseStatusException rse) throw rse;
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Could not retrieve Veo generation status: " + ex.getMessage());
        }
    }
}
