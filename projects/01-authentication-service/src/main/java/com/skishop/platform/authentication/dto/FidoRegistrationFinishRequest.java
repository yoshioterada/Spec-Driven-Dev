package com.skishop.platform.authentication.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record FidoRegistrationFinishRequest(
        @NotBlank(message = "Method id is required") String methodId,
        @NotBlank(message = "Credential id is required") String credentialId,
        @NotBlank(message = "Client data JSON is required") String clientDataJson,
        @NotBlank(message = "Attestation object is required") String attestationObject,
        @NotNull(message = "Signature count is required") Long signatureCount,
        List<String> transports,
        boolean backupEligible,
        boolean backupState,
        boolean userVerificationInitialized) {
}
