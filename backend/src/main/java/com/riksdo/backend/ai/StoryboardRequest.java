package com.riksdo.backend.ai;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record StoryboardRequest(
    @NotBlank String prompt,
    @NotBlank String language,
    @Min(15) @Max(300) int durationSeconds,
    String aspectRatio,
    String inputMode
) {}