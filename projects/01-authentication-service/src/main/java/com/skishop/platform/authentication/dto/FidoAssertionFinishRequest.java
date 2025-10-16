package com.skishop.platform.authentication.dto;

import jakarta.validation.constraints.NotBlank;

public record FidoAssertionFinishRequest(
        @NotBlank(message = "Method id is required") String methodId,
        @NotBlank(message = "Credential id is required") String credentialId,
        @NotBlank(message = "Client data JSON is required") String clientDataJson,
        @NotBlank(message = "Authenticator data is required") String authenticatorData,
        @NotBlank(message = "Signature is required") String signature) {
}
