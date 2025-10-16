package com.skishop.platform.usermanagement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeleteProfileRequest(
        @NotBlank(message = "requestedBy is required")
        @Size(max = 64, message = "requestedBy must be at most 64 characters")
        String requestedBy,

        @Size(max = 256, message = "reason must be at most 256 characters")
        String reason
) { }
