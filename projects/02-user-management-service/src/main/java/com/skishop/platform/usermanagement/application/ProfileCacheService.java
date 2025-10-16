package com.skishop.platform.usermanagement.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.config.ProfileCacheProperties;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class ProfileCacheService {

    private static final Logger log = LoggerFactory.getLogger(ProfileCacheService.class);

    private final ProfileCacheProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Counter cacheHitCounter;
    private final Counter cacheMissCounter;
    private final Counter cacheWriteCounter;
    private final Counter cacheEvictCounter;
    private final Counter cacheErrorCounter;
    private final Bulkhead cacheBulkhead;

    public ProfileCacheService(
            ProfileCacheProperties properties,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            BulkheadRegistry bulkheadRegistry) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.cacheHitCounter = meterRegistry.counter("user.profile.cache.events", "event", "hit");
        this.cacheMissCounter = meterRegistry.counter("user.profile.cache.events", "event", "miss");
        this.cacheWriteCounter = meterRegistry.counter("user.profile.cache.events", "event", "write");
        this.cacheEvictCounter = meterRegistry.counter("user.profile.cache.events", "event", "evict");
        this.cacheErrorCounter = meterRegistry.counter("user.profile.cache.events", "event", "error");
        this.cacheBulkhead = bulkheadRegistry.bulkhead("profile-cache");
    }

    public Optional<ProfileView> retrieve(String profileId) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        if (!cacheBulkhead.tryAcquirePermission()) {
            cacheErrorCounter.increment();
            log.debug("Cache bulkhead saturated while retrieving profile {}", profileId);
            return Optional.empty();
        }
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey(profileId));
            if (cached == null) {
                cacheMissCounter.increment();
                return Optional.empty();
            }
            CachedProfilePayload payload = objectMapper.readValue(cached, CachedProfilePayload.class);
            cacheHitCounter.increment();
            return Optional.of(payload.toView().withFromCache(true));
        } catch (Exception ex) {
            cacheErrorCounter.increment();
            log.warn("Failed to read profile {} from cache", profileId, ex);
            return Optional.empty();
        } finally {
            cacheBulkhead.releasePermission();
        }
    }

    public void store(ProfileView view) {
        if (!properties.isEnabled()) {
            return;
        }
        if (!cacheBulkhead.tryAcquirePermission()) {
            cacheErrorCounter.increment();
            log.debug("Cache bulkhead saturated while storing profile {}", view.userId());
            return;
        }
        try {
            CachedProfilePayload payload = CachedProfilePayload.from(view.withFromCache(false));
            Duration ttl = properties.getTtl();
            if (ttl == null || ttl.isNegative() || ttl.isZero()) {
                redisTemplate.opsForValue().set(cacheKey(view.userId()), objectMapper.writeValueAsString(payload));
            } else {
                redisTemplate.opsForValue()
                        .set(cacheKey(view.userId()), objectMapper.writeValueAsString(payload), ttl);
            }
            cacheWriteCounter.increment();
        } catch (JsonProcessingException ex) {
            cacheErrorCounter.increment();
            log.warn("Failed to serialise profile {} for cache", view.userId(), ex);
        } finally {
            cacheBulkhead.releasePermission();
        }
    }

    public void evict(String profileId) {
        if (!properties.isEnabled()) {
            return;
        }
        if (!cacheBulkhead.tryAcquirePermission()) {
            cacheErrorCounter.increment();
            log.debug("Cache bulkhead saturated while evicting profile {}", profileId);
            return;
        }
        try {
            redisTemplate.delete(cacheKey(profileId));
            cacheEvictCounter.increment();
        } catch (Exception ex) {
            cacheErrorCounter.increment();
            log.warn("Failed to evict profile {} from cache", profileId, ex);
        } finally {
            cacheBulkhead.releasePermission();
        }
    }

    private String cacheKey(String profileId) {
        return properties.getKeyPrefix() + profileId;
    }

    private record CachedProfilePayload(
            String userId,
            String firstName,
            String lastName,
            String email,
            String locale,
            boolean marketingOptIn,
            String createdAt,
            String updatedAt,
            String lastAuthenticatedAt,
            long version
    ) {
        private static CachedProfilePayload from(ProfileView view) {
            return new CachedProfilePayload(
                    view.userId(),
                    view.firstName(),
                    view.lastName(),
                    view.email(),
                    view.locale(),
                    view.marketingOptIn(),
                    view.createdAt().toString(),
                    view.updatedAt().toString(),
                    view.lastAuthenticatedAt() != null ? view.lastAuthenticatedAt().toString() : null,
                    view.version());
        }

        private ProfileView toView() {
            return new ProfileView(
                    userId,
                    firstName,
                    lastName,
                    email,
                    locale,
                    marketingOptIn,
                    OffsetDateTimeParser.parse(createdAt),
                    OffsetDateTimeParser.parse(updatedAt),
                    OffsetDateTimeParser.parseNullable(lastAuthenticatedAt),
                    version,
                    false);
        }
    }

    private static final class OffsetDateTimeParser {
        private OffsetDateTimeParser() {}

        static java.time.OffsetDateTime parse(String value) {
            return java.time.OffsetDateTime.parse(value);
        }

        static java.time.OffsetDateTime parseNullable(String value) {
            return value == null ? null : java.time.OffsetDateTime.parse(value);
        }
    }
}
