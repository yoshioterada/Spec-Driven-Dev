package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.config.PreferenceRateLimiterProperties;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Collections;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

@Service
class PreferenceRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(PreferenceRateLimiter.class);

    private static final String SCRIPT_SOURCE =
            "local current = redis.call('INCR', KEYS[1])\n"
                    + "if current == 1 then\n"
                    + "  redis.call('PEXPIRE', KEYS[1], ARGV[2])\n"
                    + "else\n"
                    + "  local ttl = redis.call('PTTL', KEYS[1])\n"
                    + "  if ttl < 0 then\n"
                    + "    redis.call('PEXPIRE', KEYS[1], ARGV[2])\n"
                    + "  end\n"
                    + "end\n"
                    + "if current > tonumber(ARGV[1]) then\n"
                    + "  return 0\n"
                    + "end\n"
                    + "return 1";

    private static final RedisScript<Long> SCRIPT = new DefaultRedisScript<>(SCRIPT_SOURCE, Long.class);

    private final PreferenceRateLimiterProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final RateLimiter rateLimiter;
    private final Counter allowedCounter;
    private final Counter rejectedCounter;

    PreferenceRateLimiter(
            PreferenceRateLimiterProperties properties,
            StringRedisTemplate redisTemplate,
            MeterRegistry meterRegistry) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        RateLimiterConfig config = RateLimiterConfig.custom()
                .limitForPeriod(Math.max(1, properties.getLimit()))
                .limitRefreshPeriod(properties.getWindow())
                .timeoutDuration(Duration.ZERO)
                .build();
        this.rateLimiter = RateLimiter.of("preferences-write", config);
        this.allowedCounter = meterRegistry.counter("user.preferences.rate_limit.allowed");
        this.rejectedCounter = meterRegistry.counter("user.preferences.rate_limit.rejected");
    }

    void ensureAllowed(String profileId, ProfilePreferenceKey key, String actorId, String source) {
        if (!properties.isEnabled()) {
            return;
        }

        if (!rateLimiter.acquirePermission()) {
            rejectedCounter.increment();
            throw createException(profileId, key, actorId, source, "local-rate-limiter");
        }

        String redisKey = properties.getRedisKeyPrefix()
                + profileId
                + ":"
                + key.name().toLowerCase(Locale.ROOT);
        Long allowed = redisTemplate.execute(
                SCRIPT,
                Collections.singletonList(redisKey),
                String.valueOf(Math.max(1, properties.getLimit())),
                String.valueOf(Math.max(1, properties.getWindow().toMillis())));
        if (allowed == null || allowed == 0L) {
            rejectedCounter.increment();
            throw createException(profileId, key, actorId, source, "redis-rate-limiter");
        }

        allowedCounter.increment();
    }

    private PreferenceRateLimitExceededException createException(
            String profileId, ProfilePreferenceKey key, String actorId, String source, String limiter) {
        log.warn(
                "Rate limit exceeded for profile {} preference {} by actor {} (source: {}, limiter: {})",
                profileId,
                key,
                actorId,
                source,
                limiter);
        return new PreferenceRateLimitExceededException(
                profileId, key, source, actorId, properties.getRetryAfter());
    }
}
