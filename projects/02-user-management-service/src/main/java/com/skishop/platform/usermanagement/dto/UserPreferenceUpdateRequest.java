package com.skishop.platform.usermanagement.dto;

import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceClassification;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UserPreferenceUpdateRequest(
        @NotBlank(message = "value is required")
        @Size(max = 256, message = "value must be at most 256 characters")
        String value,

        @NotBlank(message = "source is required")
        @Size(max = 64, message = "source must be at most 64 characters")
        String source,

        @NotBlank(message = "actorId is required")
        @Size(max = 64, message = "actorId must be at most 64 characters")
        String actorId,

        ProfilePreferenceClassification classification
) { }
