package com.skishop.platform.support.infrastructure.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Service for signing and verifying events using HMAC-SHA256.
 * Implements ADR-0008 event signing requirements.
 */
@Service
public class EventSigningService {

    private static final Logger log = LoggerFactory.getLogger(EventSigningService.class);
    private static final String HMAC_SHA256 = "HmacSHA256";

    @Value("${support.event.signing.key-id:key-001}")
    private String activeKeyId;

    @Value("${support.event.signing.secret:changeme-in-production}")
    private String signingSecret;

    @Value("${support.event.signing.enabled:false}")
    private boolean signingEnabled;

    /**
     * Sign an event payload with HMAC-SHA256.
     * 
     * @param payload The event payload to sign
     * @return Base64-encoded signature
     */
    public String signEvent(String payload) {
        if (!signingEnabled) {
            log.debug("Event signing disabled, skipping");
            return null;
        }

        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            SecretKeySpec secretKeySpec = new SecretKeySpec(
                signingSecret.getBytes(StandardCharsets.UTF_8), 
                HMAC_SHA256
            );
            mac.init(secretKeySpec);
            
            byte[] signatureBytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            String signature = Base64.getEncoder().encodeToString(signatureBytes);
            
            log.debug("Signed event with key ID {}", activeKeyId);
            return signature;
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            log.error("Failed to sign event", e);
            throw new RuntimeException("Event signing failed", e);
        }
    }

    /**
     * Verify an event signature.
     * 
     * @param payload The event payload
     * @param signature The signature to verify
     * @param keyId The key ID used for signing
     * @return true if signature is valid
     */
    public boolean verifySignature(String payload, String signature, String keyId) {
        if (!signingEnabled) {
            log.debug("Event signing disabled, skipping verification");
            return true;
        }

        if (signature == null || keyId == null) {
            log.warn("Missing signature or key ID");
            return false;
        }

        if (!activeKeyId.equals(keyId)) {
            log.warn("Unknown key ID: {}. Expected: {}", keyId, activeKeyId);
            return false;
        }

        try {
            String expectedSignature = signEvent(payload);
            boolean valid = signature.equals(expectedSignature);
            
            if (!valid) {
                log.warn("Signature mismatch for key ID {}", keyId);
            }
            
            return valid;
        } catch (Exception e) {
            log.error("Failed to verify signature", e);
            return false;
        }
    }

    /**
     * Get the active key ID for signing.
     */
    public String getActiveKeyId() {
        return activeKeyId;
    }

    /**
     * Check if event signing is enabled.
     */
    public boolean isSigningEnabled() {
        return signingEnabled;
    }
}
