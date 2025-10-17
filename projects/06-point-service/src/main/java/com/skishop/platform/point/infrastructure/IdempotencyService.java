package com.skishop.platform.point.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

@Service
public class IdempotencyService {

    private static final Logger logger = LoggerFactory.getLogger(IdempotencyService.class);
    private static final Duration DEFAULT_TTL = Duration.ofMinutes(30);
    private static final String KEY_PREFIX = "idempotency:";

    private final RedisTemplate<String, String> idempotencyRedisTemplate;

    public IdempotencyService(@Qualifier("idempotencyRedisTemplate") RedisTemplate<String, String> idempotencyRedisTemplate) {
        this.idempotencyRedisTemplate = idempotencyRedisTemplate;
    }

    /**
     * Check if request was already processed
     * @param idempotencyKey The unique idempotency key from request header
     * @return Previous response if exists
     */
    public Optional<String> getResponse(String idempotencyKey) {
        String key = KEY_PREFIX + idempotencyKey;
        String response = idempotencyRedisTemplate.opsForValue().get(key);
        if (response != null) {
            logger.info("Idempotency key {} found, returning cached response", idempotencyKey);
        }
        return Optional.ofNullable(response);
    }

    /**
     * Store response for idempotency tracking
     * @param idempotencyKey The unique idempotency key
     * @param response The response to cache (JSON or status)
     */
    public void storeResponse(String idempotencyKey, String response) {
        String key = KEY_PREFIX + idempotencyKey;
        idempotencyRedisTemplate.opsForValue().set(key, response, DEFAULT_TTL);
        logger.debug("Stored idempotency response for key {}", idempotencyKey);
    }

    /**
     * Try to acquire lock for processing (prevent concurrent duplicate requests)
     * @param idempotencyKey The unique idempotency key
     * @return true if lock acquired (can proceed), false if already being processed
     */
    public boolean tryLock(String idempotencyKey) {
        String lockKey = KEY_PREFIX + "lock:" + idempotencyKey;
        Boolean acquired = idempotencyRedisTemplate.opsForValue()
                .setIfAbsent(lockKey, "processing", Duration.ofSeconds(30));
        return Boolean.TRUE.equals(acquired);
    }

    /**
     * Release lock after processing
     * @param idempotencyKey The unique idempotency key
     */
    public void releaseLock(String idempotencyKey) {
        String lockKey = KEY_PREFIX + "lock:" + idempotencyKey;
        idempotencyRedisTemplate.delete(lockKey);
    }
}
