package com.skishop.platform.usermanagement.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
class PreferenceIdempotencyService {

    private static final String DELETE_PREFIX = "usermgmt:idempotency:preference:delete:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    PreferenceIdempotencyService(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Value("${idempotency.preference.ttl:PT30M}") Duration ttl) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.ttl = ttl;
    }

    Optional<PreferenceDeleteResult> findDelete(
            String keyHash, String requestHash, String profileId, ProfilePreferenceKey preferenceKey) {
        return readValue(DELETE_PREFIX + keyHash, CachedDelete.class)
                .map(entry -> {
                    validateRequestHash(entry.requestHash(), requestHash, profileId, preferenceKey);
                    return new PreferenceDeleteResult(entry.deleted(), true);
                });
    }

    void storeDelete(String keyHash, String requestHash, boolean deleted) {
        writeValue(DELETE_PREFIX + keyHash, new CachedDelete(requestHash, deleted));
    }

    private <T> Optional<T> readValue(String key, Class<T> type) {
        String value = redisTemplate.opsForValue().get(key);
        if (!StringUtils.hasText(value)) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(value, type));
        } catch (JsonProcessingException ex) {
            redisTemplate.delete(key);
            throw new IllegalStateException("Unable to deserialize preference idempotency cache entry", ex);
        }
    }

    private void writeValue(String key, Object value) {
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize preference idempotency cache entry", ex);
        }
    }

    private static void validateRequestHash(
            String existingHash, String expectedHash, String profileId, ProfilePreferenceKey preferenceKey) {
        if (!existingHash.equals(expectedHash)) {
            throw new PreferenceIdempotencyMismatchException(profileId, preferenceKey);
        }
    }

    private record CachedDelete(String requestHash, boolean deleted) {}
}
