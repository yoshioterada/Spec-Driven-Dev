package com.skishop.platform.delivery.infrastructure.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * Redis-based idempotency service for command operations.
 * Stores request hashes and responses to prevent duplicate processing.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class IdempotencyService {

    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper;

    private static final String IDEMPOTENCY_KEY_PREFIX = "idempotency:";
    private static final Duration DEFAULT_TTL = Duration.ofMinutes(30);

    /**
     * Check if a request with this idempotency key has been processed.
     *
     * @param idempotencyKey the idempotency key
     * @return optional cached response
     */
    public Optional<String> getCachedResponse(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }

        String key = buildIdempotencyKey(idempotencyKey);
        String cachedResponse = redisTemplate.opsForValue().get(key);

        if (cachedResponse != null) {
            log.info("Idempotent request detected: {}", idempotencyKey);
            return Optional.of(cachedResponse);
        }

        return Optional.empty();
    }

    /**
     * Store a response for an idempotency key.
     *
     * @param idempotencyKey the idempotency key
     * @param response the response object to cache
     */
    public void storeResponse(String idempotencyKey, Object response) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return;
        }

        try {
            String key = buildIdempotencyKey(idempotencyKey);
            String value = objectMapper.writeValueAsString(response);
            redisTemplate.opsForValue().set(key, value, DEFAULT_TTL);
            log.debug("Stored idempotent response: {}", idempotencyKey);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize response for idempotency key: {}", idempotencyKey, e);
        }
    }

    /**
     * Mark a request as processing to prevent concurrent duplicate requests.
     *
     * @param idempotencyKey the idempotency key
     * @return true if successfully marked, false if already being processed
     */
    public boolean markAsProcessing(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return true;
        }

        String key = buildIdempotencyKey(idempotencyKey);
        String lockKey = key + ":lock";
        
        Boolean success = redisTemplate.opsForValue().setIfAbsent(lockKey, "processing", Duration.ofMinutes(5));
        
        if (Boolean.TRUE.equals(success)) {
            log.debug("Marked request as processing: {}", idempotencyKey);
            return true;
        }

        log.warn("Request already being processed: {}", idempotencyKey);
        return false;
    }

    /**
     * Release the processing lock for an idempotency key.
     *
     * @param idempotencyKey the idempotency key
     */
    public void releaseProcessingLock(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return;
        }

        String key = buildIdempotencyKey(idempotencyKey);
        String lockKey = key + ":lock";
        redisTemplate.delete(lockKey);
        log.debug("Released processing lock: {}", idempotencyKey);
    }

    /**
     * Build Redis key for idempotency.
     */
    private String buildIdempotencyKey(String idempotencyKey) {
        return IDEMPOTENCY_KEY_PREFIX + idempotencyKey;
    }
}
