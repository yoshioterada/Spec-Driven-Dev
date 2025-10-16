package com.skishop.platform.authentication.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AuthSessionRequest(
        @NotBlank(message = "Authorization code must be provided") String code,
        @NotBlank(message = "Code verifier is required for PKCE flows")
        @Size(min = 43, max = 128, message = "Code verifier must be between 43 and 128 characters")
        @Pattern(regexp = "^[A-Za-z0-9\\-\\._~]+$",
                message = "Code verifier must contain only unreserved URI characters per RFC 7636") String codeVerifier,
        @NotBlank(message = "Redirect URI is required") String redirectUri) {
}
