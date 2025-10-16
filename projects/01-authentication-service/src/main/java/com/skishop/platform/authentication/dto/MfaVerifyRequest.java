package com.skishop.platform.authentication.dto;

import jakarta.validation.constraints.NotBlank;

public record MfaVerifyRequest(
        @NotBlank(message = "MFA method identifier is required") String methodId,
        @NotBlank(message = "One-time passcode must be provided") String otp) {
}
