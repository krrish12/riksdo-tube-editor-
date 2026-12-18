package com.riksdo.backend.ai;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GeminiService {
    private final RestClient client;
    private final String apiKey;
    private final String model;

    public GeminiService(
        @Value("${riksdo.gemini.base-url}") String baseUrl,
        @Value("${riksdo.gemini.api-key}") String apiKey,
        @Value("${riksdo.gemini.model}") String model
    ) {
        this.client = RestClient.builder().baseUrl(baseUrl).build();
        this.apiKey = apiKey;
        this.model = model;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createStoryboard(StoryboardRequest request) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Gemini is not configured. Set GEMINI_API_KEY on the backend.");
        }

        String instruction = """
            You are a professional mobile video producer. Create a production-ready storyboard.
            Return valid JSON only, with keys: title, logline, narration, scenes.
            scenes must be an array containing between 2 and 20 scenes. Each scene must contain:
            sceneNumber, durationSeconds, visualPrompt, narration, onScreenText, cameraDirection,
            transition. Set each durationSeconds to an integer from 5 to 15 and distribute scene
            durations so their sum approximates the requested total project duration. Respect the
            requested language, aspect ratio and input mode.
            Write narration naturally in the requested language. Keep visual prompts detailed
            and suitable for a general audience. Do not claim that video has already been rendered.
            """;
        String prompt = instruction
            + "\n\nIdea: " + request.prompt()
            + "\nLanguage: " + request.language()
            + "\nTotal duration seconds: " + request.durationSeconds()
            + "\nAspect ratio: " + (request.aspectRatio() == null ? "9:16" : request.aspectRatio())
            + "\nInput mode: " + (request.inputMode() == null ? "text" : request.inputMode());

        Map<String, Object> body = Map.of(
            "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
            "generationConfig", Map.of("responseMimeType", "application/json", "temperature", 0.7)
        );

        try {
            Map response = client.post()
                .uri("/models/" + model + ":generateContent")
                .header("x-goog-api-key", apiKey)
                .body(body)
                .retrieve()
                .body(Map.class);
            if (response == null) throw new IllegalStateException("Empty Gemini response");
            List candidates = (List) response.get("candidates");
            Map first = (Map) candidates.get(0);
            Map content = (Map) first.get("content");
            List parts = (List) content.get("parts");
            String json = String.valueOf(((Map) parts.get(0)).get("text"));
            return Map.of("storyboardJson", json, "model", model);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Gemini storyboard generation failed: " + ex.getMessage());
        }
    }
}