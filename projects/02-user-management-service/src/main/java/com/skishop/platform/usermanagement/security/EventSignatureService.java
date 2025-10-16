package com.skishop.platform.usermanagement.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class EventSignatureService {

    private static final String HMAC_SHA256 = "HmacSHA256";

    private final SecurityKeyManager keyManager;

    public EventSignatureService(SecurityKeyManager keyManager) {
        this.keyManager = Objects.requireNonNull(keyManager);
    }

    public SignatureEnvelope sign(String payload) {
        KeyMaterial keyMaterial = keyManager.getActiveSigningKey();
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(keyMaterial.keyBytes(), HMAC_SHA256));
            byte[] signatureBytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return new SignatureEnvelope(keyMaterial.keyId(), Base64.getEncoder().encodeToString(signatureBytes));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to calculate event signature", ex);
        }
    }

    public record SignatureEnvelope(String keyId, String signature) {}
}
