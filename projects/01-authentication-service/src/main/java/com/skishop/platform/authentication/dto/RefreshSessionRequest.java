package com.skishop.platform.authentication.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Request DTO carrying a refresh token to obtain a new access session.
 * (Ensure this file is located at: src/main/java/com/skishop/platform/authentication/dto/)
 */
public record RefreshSessionRequest(
        @NotBlank(message = "Refresh token must be supplied") String refreshToken) {
}
