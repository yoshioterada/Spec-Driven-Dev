package com.skishop.platform.delivery.infrastructure.webhook;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

@Component
@Slf4j
public class WebhookSignatureValidator {
    
    private static final String HMAC_SHA256 = "HmacSHA256";
    
    @Value("${delivery.webhooks.signing-key:default-webhook-secret-key-change-in-production}")
    private String signingKey;
    
    /**
     * Validates webhook signature using HMAC-SHA256
     * 
     * @param payload The raw payload string
     * @param providedSignature The signature from X-Webhook-Signature header
     * @param keyId The key ID from X-Webhook-Key-Id header (for key rotation)
     * @return true if signature is valid, false otherwise
     */
    public boolean validateSignature(String payload, String providedSignature, String keyId) {
        if (payload == null || providedSignature == null) {
            log.warn("Webhook validation failed: payload or signature is null");
            return false;
        }
        
        try {
            String expectedSignature = generateSignature(payload, getKeyForId(keyId));
            
            // Use constant-time comparison to prevent timing attacks
            return constantTimeEquals(expectedSignature, providedSignature);
        } catch (Exception e) {
            log.error("Error validating webhook signature", e);
            return false;
        }
    }
    
    /**
     * Generates HMAC-SHA256 signature for the given payload
     * 
     * @param payload The payload to sign
     * @param secretKey The secret key to use for signing
     * @return Base64-encoded signature
     */
    public String generateSignature(String payload, String secretKey) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            SecretKeySpec secretKeySpec = new SecretKeySpec(
                secretKey.getBytes(StandardCharsets.UTF_8), 
                HMAC_SHA256
            );
            mac.init(secretKeySpec);
            
            byte[] signatureBytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signatureBytes);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new RuntimeException("Error generating webhook signature", e);
        }
    }
    
    /**
     * Constant-time string comparison to prevent timing attacks
     */
    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        
        byte[] aBytes = a.getBytes(StandardCharsets.UTF_8);
        byte[] bBytes = b.getBytes(StandardCharsets.UTF_8);
        
        return MessageDigest.isEqual(aBytes, bBytes);
    }
    
    /**
     * Gets the signing key for the given key ID (supports key rotation)
     * In production, this would look up keys from a secure key store
     */
    private String getKeyForId(String keyId) {
        // For now, return the default key
        // TODO: Implement key rotation with Azure Key Vault in production
        return signingKey;
    }
}
