package com.skishop.platform.coupon.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Service
public class RateLimitService {

    private static final Logger logger = LoggerFactory.getLogger(RateLimitService.class);
    private static final String RATE_LIMIT_PREFIX = "ratelimit:";

    private final RedisTemplate<String, String> redisTemplate;
    private final MetricsService metricsService;

    public RateLimitService(RedisTemplate<String, String> redisTemplate,
                           MetricsService metricsService) {
        this.redisTemplate = redisTemplate;
        this.metricsService = metricsService;
    }

    public boolean checkRateLimit(String key, int maxRequests, Duration window) {
        try {
            String redisKey = RATE_LIMIT_PREFIX + key;
            Long currentCount = redisTemplate.opsForValue().increment(redisKey);

            if (currentCount == null) {
                return true;
            }

            if (currentCount == 1) {
                redisTemplate.expire(redisKey, window.getSeconds(), TimeUnit.SECONDS);
            }

            if (currentCount > maxRequests) {
                logger.warn("Rate limit exceeded for key: {}, count: {}, max: {}", key, currentCount, maxRequests);
                metricsService.recordFraudFlagged("rate_limit_exceeded");
                return false;
            }

            return true;
        } catch (Exception e) {
            logger.error("Error checking rate limit for key: {}", key, e);
            // Fail open - allow request if rate limiting fails
            return true;
        }
    }

    public boolean checkCustomerRateLimit(String customerId, int maxRequests, Duration window) {
        return checkRateLimit("customer:" + customerId, maxRequests, window);
    }

    public boolean checkIpRateLimit(String ipAddress, int maxRequests, Duration window) {
        return checkRateLimit("ip:" + ipAddress, maxRequests, window);
    }

    public void resetRateLimit(String key) {
        try {
            String redisKey = RATE_LIMIT_PREFIX + key;
            redisTemplate.delete(redisKey);
            logger.info("Rate limit reset for key: {}", key);
        } catch (Exception e) {
            logger.error("Error resetting rate limit for key: {}", key, e);
        }
    }
}
