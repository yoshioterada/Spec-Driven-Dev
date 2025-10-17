package com.skishop.platform.sales.infrastructure.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Service for hashing PII data in logs and audit trails.
 * Spec §7 - PII logging with hashed identifiers.
 * 
 * Uses SHA-256 with salt for one-way hashing.
 */
@Service
public class HashingService {
    
    @Value("${security.hashing.salt:default-salt-change-in-production}")
    private String salt;
    
    /**
     * Hash a value with SHA-256 and salt.
     * Used for masking PII in logs (userId, email, phone, etc.)
     */
    public String sha256WithSalt(String value) {
        if (value == null) {
            return null;
        }
        
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String saltedValue = value + salt;
            byte[] hash = digest.digest(saltedValue.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
    
    /**
     * Hash user ID for logging.
     */
    public String hashUserId(String userId) {
        if (userId == null) {
            return null;
        }
        String hash = sha256WithSalt(userId);
        return hash != null ? "user:" + hash.substring(0, 16) : null;
    }
    
    /**
     * Hash email for logging.
     */
    public String hashEmail(String email) {
        if (email == null) {
            return null;
        }
        String hash = sha256WithSalt(email);
        return hash != null ? "email:" + hash.substring(0, 16) : null;
    }
    
    /**
     * Hash phone for logging.
     */
    public String hashPhone(String phone) {
        if (phone == null) {
            return null;
        }
        String hash = sha256WithSalt(phone);
        return hash != null ? "phone:" + hash.substring(0, 16) : null;
    }
}
