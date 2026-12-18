package com.riksdo.backend.ai;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AiController {
    private final GeminiService geminiService;
    public AiController(GeminiService geminiService) { this.geminiService = geminiService; }

    @GetMapping("/health")
    public Map<String, String> health() { return Map.of("status", "ok", "service", "riksdo-ai-backend"); }

    @PostMapping("/ai/storyboard")
    public Map<String, Object> storyboard(@Valid @RequestBody StoryboardRequest request) {
        return geminiService.createStoryboard(request);
    }
}