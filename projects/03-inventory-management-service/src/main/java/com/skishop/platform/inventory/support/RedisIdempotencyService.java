package com.skishop.platform.inventory.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.config.InventoryReservationProperties;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class RedisIdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(RedisIdempotencyService.class);
    private static final String PREFIX = "inventory:idempotency:";

    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;
    private final InventoryReservationProperties reservationProperties;

    public RedisIdempotencyService(
            StringRedisTemplate stringRedisTemplate,
            ObjectMapper objectMapper,
            InventoryReservationProperties reservationProperties) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.objectMapper = objectMapper;
        this.reservationProperties = reservationProperties;
    }

    public Optional<StoredIdempotencyRecord> find(String key) {
        String raw = stringRedisTemplate.opsForValue().get(redisKey(key));
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(raw, StoredIdempotencyRecord.class));
        } catch (JsonProcessingException e) {
            log.warn("Failed to deserialize idempotency record for key {}", key, e);
            return Optional.empty();
        }
    }

    public void store(String key, String requestHash, Object responseBody, int statusCode) {
        try {
            String payload = objectMapper.writeValueAsString(responseBody);
            StoredIdempotencyRecord record = new StoredIdempotencyRecord(
                    requestHash, payload, statusCode, OffsetDateTime.now(ZoneOffset.UTC));
            Duration ttl = Duration.ofSeconds(reservationProperties.getIdempotencyTtlSeconds());
            stringRedisTemplate.opsForValue().set(redisKey(key), objectMapper.writeValueAsString(record), ttl);
        } catch (JsonProcessingException ex) {
            log.warn("Unable to persist idempotency response for key {}", key, ex);
        }
    }

    public String hashRequest(Object request) {
        try {
            byte[] serialized = objectMapper.writeValueAsBytes(request);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(serialized);
            return Base64.getEncoder().encodeToString(hash);
        } catch (JsonProcessingException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Failed to compute idempotency hash", ex);
        }
    }

    private String redisKey(String key) {
        return PREFIX + key;
    }

    public record StoredIdempotencyRecord(String requestHash, String payload, int statusCode, OffsetDateTime storedAt) {}
}
