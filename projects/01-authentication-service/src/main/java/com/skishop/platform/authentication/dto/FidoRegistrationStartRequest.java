package com.skishop.platform.authentication.dto;

import jakarta.validation.constraints.NotNull;

public record FidoRegistrationStartRequest(
        @NotNull(message = "Resident key preference is required") Boolean residentKey,
        @NotNull(message = "User verification requirement is required") String userVerification,
        String authenticatorAttachment,
        boolean attestation) {
}
