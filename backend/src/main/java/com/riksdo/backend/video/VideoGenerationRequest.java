package com.riksdo.backend.video;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record VideoGenerationRequest(
    @NotBlank String prompt,
    String aspectRatio,
    @Min(5) @Max(15) Integer durationSeconds,
    String imageBase64,
    String imageMimeType
) {}
