package com.skishop.platform.point.infrastructure;

import com.skishop.platform.point.dto.LoyaltyBalanceDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * Redis-based caching layer for loyalty balance projections.
 * Implements cache-first reads with Postgres fallback per spec §3.1 and §6.
 */
@Service
public class LoyaltyBalanceCacheService {

    private static final Logger logger = LoggerFactory.getLogger(LoyaltyBalanceCacheService.class);
    private static final String BALANCE_KEY_PREFIX = "loyalty:balance:";
    private static final Duration BALANCE_TTL = Duration.ofMinutes(5);

    private final RedisTemplate<String, Object> redisTemplate;

    public LoyaltyBalanceCacheService(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Gets a cached balance for a customer.
     */
    public Optional<LoyaltyBalanceDto> getBalance(String customerId) {
        try {
            String key = BALANCE_KEY_PREFIX + customerId;
            Object cached = redisTemplate.opsForValue().get(key);
            
            if (cached instanceof LoyaltyBalanceDto) {
                logger.debug("Cache hit for customer balance: {}", customerId);
                return Optional.of((LoyaltyBalanceDto) cached);
            }
            
            logger.debug("Cache miss for customer balance: {}", customerId);
            return Optional.empty();
        } catch (Exception e) {
            logger.warn("Failed to retrieve balance from cache for customer {}", customerId, e);
            return Optional.empty();
        }
    }

    /**
     * Caches a balance for a customer with TTL.
     */
    public void cacheBalance(String customerId, LoyaltyBalanceDto balance) {
        try {
            String key = BALANCE_KEY_PREFIX + customerId;
            redisTemplate.opsForValue().set(key, balance, BALANCE_TTL);
            logger.debug("Cached balance for customer: {}", customerId);
        } catch (Exception e) {
            logger.error("Failed to cache balance for customer {}", customerId, e);
        }
    }

    /**
     * Invalidates cached balance for a customer.
     */
    public void invalidateBalance(String customerId) {
        try {
            String key = BALANCE_KEY_PREFIX + customerId;
            redisTemplate.delete(key);
            logger.debug("Invalidated cache for customer balance: {}", customerId);
        } catch (Exception e) {
            logger.error("Failed to invalidate cache for customer {}", customerId, e);
        }
    }

    /**
     * Updates the cached balance after a mutation.
     * This provides read-after-write consistency.
     */
    public void updateAfterMutation(String customerId, LoyaltyBalanceDto newBalance) {
        invalidateBalance(customerId);
        cacheBalance(customerId, newBalance);
    }
}
