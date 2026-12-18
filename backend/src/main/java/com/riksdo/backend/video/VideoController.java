package com.riksdo.backend.video;

import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/videos")
public class VideoController {
    private final VeoService veoService;
    public VideoController(VeoService veoService) { this.veoService = veoService; }

    @PostMapping("/generate")
    public Map<String, Object> generate(@RequestBody VideoGenerationRequest request) {
        return veoService.start(request);
    }

    @GetMapping("/operations")
    public Map<String, Object> status(@RequestParam String name) {
        return veoService.status(name);
    }
}
