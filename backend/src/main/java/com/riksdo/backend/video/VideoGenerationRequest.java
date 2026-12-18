package com.riksdo.backend.video;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record VideoGenerationRequest(
    @NotBlank String prompt,
    String aspectRatio,
    @Min(4) @Max(8) Integer durationSeconds
) {}
