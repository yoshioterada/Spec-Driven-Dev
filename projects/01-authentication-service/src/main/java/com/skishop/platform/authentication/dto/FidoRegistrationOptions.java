package com.skishop.platform.authentication.dto;

import java.time.Instant;
import java.util.List;

public record FidoRegistrationOptions(
        String challenge,
        FidoPublicKeyCredentialRpEntity rp,
        FidoPublicKeyCredentialUserEntity user,
        List<FidoCredentialParameter> pubKeyCredParams,
        FidoAuthenticatorSelection authenticatorSelection,
        String attestation,
        Long timeout,
        List<String> excludeCredentials,
        Instant expiresAt) {
}
