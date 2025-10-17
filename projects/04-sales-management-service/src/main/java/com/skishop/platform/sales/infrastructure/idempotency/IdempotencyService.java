package com.skishop.platform.sales.infrastructure.idempotency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.sales.infrastructure.rest.exception.IdempotencyConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Redis-backed idempotency service with 30-minute TTL.
 * Prevents duplicate order creation by validating Idempotency-Key headers.
 */
@Service
public class IdempotencyService {
    
    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final String KEY_PREFIX = "idempotency:orders:";
    
    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;
    
    public IdempotencyService(RedisTemplate<String, String> redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Check if an idempotency key has been processed before.
     * 
     * @param idempotencyKey The idempotency key from the request header
     * @param requestBody The request body to hash for comparison
     * @return Optional containing the stored record if found
     */
    public Optional<IdempotencyRecord> checkIdempotency(String idempotencyKey, String requestBody) {
        String redisKey = KEY_PREFIX + idempotencyKey;
        
        try {
            String storedValue = redisTemplate.opsForValue().get(redisKey);
            if (storedValue == null) {
                return Optional.empty();
            }
            
            IdempotencyRecord record = objectMapper.readValue(storedValue, IdempotencyRecord.class);
            
            // Verify request hash matches
            String currentHash = hashRequest(requestBody);
            if (!currentHash.equals(record.requestHash())) {
                log.warn("Idempotency key {} reused with different request body", idempotencyKey);
                // Throw 409 Conflict to prevent semantic replay issues (Spec §4)
                throw new IdempotencyConflictException(idempotencyKey);
            }
            
            log.debug("Found existing idempotency record for key: {}", idempotencyKey);
            return Optional.of(record);
            
        } catch (Exception e) {
            log.error("Failed to check idempotency for key: {}", idempotencyKey, e);
            return Optional.empty();
        }
    }
    
    /**
     * Store an idempotency record for a successful request.
     * 
     * @param idempotencyKey The idempotency key
     * @param requestBody The request body to hash
     * @param responseSnippet Brief response information for client return
     */
    public void storeIdempotency(String idempotencyKey, String requestBody, String responseSnippet) {
        String redisKey = KEY_PREFIX + idempotencyKey;
        
        try {
            String requestHash = hashRequest(requestBody);
            IdempotencyRecord record = new IdempotencyRecord(
                idempotencyKey,
                requestHash,
                "COMPLETED",
                responseSnippet,
                Instant.now()
            );
            
            String value = objectMapper.writeValueAsString(record);
            redisTemplate.opsForValue().set(redisKey, value, TTL);
            
            log.debug("Stored idempotency record for key: {} with TTL: {}s", idempotencyKey, TTL.getSeconds());
            
        } catch (Exception e) {
            log.error("Failed to store idempotency for key: {}", idempotencyKey, e);
            // Non-fatal - continue processing
        }
    }
    
    /**
     * Hash the request body for comparison.
     */
    private String hashRequest(String requestBody) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(requestBody.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
}
