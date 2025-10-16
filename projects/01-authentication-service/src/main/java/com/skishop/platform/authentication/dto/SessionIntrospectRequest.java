package com.skishop.platform.authentication.dto;

import jakarta.validation.constraints.NotBlank;

public record SessionIntrospectRequest(
        @NotBlank(message = "Token payload is required") String token) {
}
