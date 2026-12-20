package com.riksdo.backend.video;

import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/** Server-side client for the Python Diffusers inference worker. */
@Component
public class DiffusersInferenceClient {
    private final String workerUrl;
    private final String workerToken;
    private final RestClient client;

    public DiffusersInferenceClient(
        @Value("${riksdo.diffusers.worker-url:}") String workerUrl,
        @Value("${riksdo.diffusers.worker-token:}") String workerToken
    ) {
        this.workerUrl = workerUrl == null ? "" : workerUrl.trim();
        this.workerToken = workerToken == null ? "" : workerToken.trim();
        var http = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(25)).build();
        var factory = new org.springframework.http.client.JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMinutes(12));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    public byte[] generate(Map<String, Object> request) {
        if (workerUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Diffusers inference worker is not configured. Set DIFFUSERS_WORKER_URL.");
        }
        Object storyboard = request.get("storyboard");
        if (!(storyboard instanceof Map<?, ?> map)
            || !(map.get("scenes") instanceof java.util.List<?> scenes)
            || scenes.size() < 2 || scenes.size() > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Storyboard must contain between 2 and 20 scenes.");
        }
        String ratio = String.valueOf(request.getOrDefault("aspectRatio", "9:16"));
        if (!"9:16".equals(ratio) && !"16:9".equals(ratio)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "aspectRatio must be 9:16 or 16:9.");
        }
        try {
            var call = client.post()
                .uri(workerUrl.replaceAll("/+$", "") + "/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.valueOf("video/mp4"));
            if (!workerToken.isBlank()) call.header(HttpHeaders.AUTHORIZATION, "Bearer " + workerToken);
            byte[] result = call.body(request).retrieve().body(byte[].class);
            if (result == null || result.length == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Diffusers worker returned an empty MP4.");
            }
            return result;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Diffusers inference request failed: " + ex.getMessage(), ex);
        }
    }

    public Map<String, String> health() {
        return Map.of("status", workerUrl.isBlank() ? "not_configured" : "configured",
            "service", "diffusers-inference-client");
    }
}
