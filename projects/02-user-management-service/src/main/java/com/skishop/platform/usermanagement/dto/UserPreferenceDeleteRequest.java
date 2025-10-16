package com.skishop.platform.usermanagement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UserPreferenceDeleteRequest(
        @NotBlank(message = "actorId is required")
        @Size(max = 64, message = "actorId must be at most 64 characters")
        String actorId,

        @NotBlank(message = "source is required")
        @Size(max = 64, message = "source must be at most 64 characters")
        String source
) { }
