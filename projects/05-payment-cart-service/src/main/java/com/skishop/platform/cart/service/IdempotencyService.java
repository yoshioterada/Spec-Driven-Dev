package com.skishop.platform.cart.service;

import com.skishop.platform.cart.domain.IdempotencyKey;
import com.skishop.platform.cart.repository.IdempotencyKeyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Service for handling request idempotency using Redis cache with Postgres fallback.
 * Stores request fingerprints and responses with 30-minute TTL to prevent duplicate execution.
 * 
 * Spec: §1.2, §4 - Idempotency enforcement with Redis backing
 */
@Service
public class IdempotencyService {
    
    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);
    private static final String REDIS_KEY_PREFIX = "idempotency:cart:";
    private static final long DEFAULT_TTL_MINUTES = 30;
    
    private final RedisTemplate<String, String> redisTemplate;
    private final IdempotencyKeyRepository repository;
    
    @Value("${idempotency.ttl.minutes:30}")
    private long ttlMinutes;
    
    public IdempotencyService(
            RedisTemplate<String, String> redisTemplate,
            IdempotencyKeyRepository repository) {
        this.redisTemplate = redisTemplate;
        this.repository = repository;
    }
    
    /**
     * Check if a request with the given idempotency key and payload has been processed.
     * Returns cached response if found, empty optional otherwise.
     * 
     * @param idempotencyKey Unique key for the request
     * @param requestMethod HTTP method
     * @param requestPath Request path
     * @param requestPayload Request body as JSON string
     * @return Optional containing cached response if exists
     */
    public Optional<String> checkIdempotency(
            String idempotencyKey,
            String requestMethod,
            String requestPath,
            String requestPayload) {
        
        // Generate fingerprint from request details
        String fingerprint = generateFingerprint(requestMethod, requestPath, requestPayload);
        String redisKey = REDIS_KEY_PREFIX + idempotencyKey;
        
        try {
            // First check Redis cache (fast path)
            String cachedData = redisTemplate.opsForValue().get(redisKey);
            if (cachedData != null) {
                log.info("Idempotency hit in Redis for key: {}", idempotencyKey);
                // Format: fingerprint|response
                String[] parts = cachedData.split("\\|", 2);
                if (parts.length == 2 && parts[0].equals(fingerprint)) {
                    return Optional.of(parts[1]);
                } else {
                    log.warn("Fingerprint mismatch for idempotency key: {}", idempotencyKey);
                }
            }
            
            // Fallback to database
            Optional<IdempotencyKey> record = repository.findByIdempotencyKey(idempotencyKey);
            if (record.isPresent()) {
                IdempotencyKey key = record.get();
                if (key.getRequestHash().equals(fingerprint)) {
                    log.info("Idempotency hit in database for key: {}", idempotencyKey);
                    // Warm up Redis cache
                    cacheIdempotency(idempotencyKey, fingerprint, key.getResponseBody());
                    return Optional.of(key.getResponseBody());
                } else {
                    log.warn("Fingerprint mismatch in database for idempotency key: {}", idempotencyKey);
                }
            }
            
        } catch (Exception e) {
            log.error("Error checking idempotency for key: {}", idempotencyKey, e);
            // Don't fail the request on cache errors - just proceed
        }
        
        return Optional.empty();
    }
    
    /**
     * Store the idempotency record with response in Redis and database.
     * 
     * @param idempotencyKey Unique key for the request
     * @param requestMethod HTTP method
     * @param requestPath Request path
     * @param requestPayload Request body as JSON string
     * @param responseSnippet Response body snapshot (first 1000 chars)
     */
    public void storeIdempotency(
            String idempotencyKey,
            String requestMethod,
            String requestPath,
            String requestPayload,
            String responseSnippet) {
        
        String fingerprint = generateFingerprint(requestMethod, requestPath, requestPayload);
        
        try {
            // Store in Redis with TTL
            cacheIdempotency(idempotencyKey, fingerprint, responseSnippet);
            
            // Also persist in database as backup
            OffsetDateTime now = OffsetDateTime.now();
            OffsetDateTime expiresAt = now.plusMinutes(ttlMinutes);
            IdempotencyKey record = new IdempotencyKey(
                idempotencyKey, // Use idempotency key as ID
                idempotencyKey,
                requestMethod,
                requestPath,
                fingerprint,
                200, // Response status (assuming success)
                truncateResponse(responseSnippet),
                now,
                expiresAt
            );
            repository.save(record);
            
            log.debug("Stored idempotency record for key: {}", idempotencyKey);
            
        } catch (Exception e) {
            log.error("Error storing idempotency for key: {}", idempotencyKey, e);
            // Don't fail the request on storage errors
        }
    }
    
    /**
     * Cache idempotency record in Redis with TTL.
     */
    private void cacheIdempotency(String idempotencyKey, String fingerprint, String response) {
        String redisKey = REDIS_KEY_PREFIX + idempotencyKey;
        String cachedData = fingerprint + "|" + response;
        redisTemplate.opsForValue().set(redisKey, cachedData, ttlMinutes, TimeUnit.MINUTES);
    }
    
    /**
     * Generate SHA-256 fingerprint of request for deduplication.
     * Includes method, path, and payload hash.
     */
    private String generateFingerprint(String method, String path, String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String combined = method + "|" + path + "|" + (payload != null ? payload : "");
            byte[] hash = digest.digest(combined.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
    
    /**
     * Truncate response to fit database column (TEXT type, limit to 10000 chars).
     */
    private String truncateResponse(String response) {
        if (response == null) {
            return null;
        }
        return response.length() > 10000 ? response.substring(0, 10000) : response;
    }
    
    /**
     * Cleanup expired idempotency records from database.
     * Should be called by scheduled job.
     */
    public int cleanupExpiredRecords() {
        try {
            int deleted = repository.deleteExpiredKeys(OffsetDateTime.now());
            if (deleted > 0) {
                log.info("Cleaned up {} expired idempotency records", deleted);
            }
            return deleted;
        } catch (Exception e) {
            log.error("Error cleaning up expired idempotency records", e);
            return 0;
        }
    }
}
