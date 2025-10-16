package com.skishop.platform.authentication.dto;

import java.time.Instant;
import java.util.List;

public record FidoAssertionOptions(
        String challenge,
        String rpId,
        List<String> allowCredentials,
        String userVerification,
        Long timeout,
        Instant expiresAt) {
}
