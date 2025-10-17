package com.skishop.platform.point.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for managing feature flags with local cache and Redis persistence.
 * Handles FeatureFlag.Updated events and provides flag evaluation API.
 */
@Service
public class FeatureFlagService {

    private static final Logger logger = LoggerFactory.getLogger(FeatureFlagService.class);
    private static final String FLAG_KEY_PREFIX = "feature:flag:";
    private static final Duration FLAG_TTL = Duration.ofHours(24);

    // Local cache for feature flags
    private final Map<String, Object> localCache = new ConcurrentHashMap<>();
    
    private final RedisTemplate<String, Object> redisTemplate;

    @Value("${loyalty.features.tier-acceleration-enabled:false}")
    private boolean tierAccelerationEnabled;

    @Value("${loyalty.features.bonus-campaigns-enabled:false}")
    private boolean bonusCampaignsEnabled;

    @Value("${loyalty.features.fraud-risk-check-enabled:false}")
    private boolean fraudRiskCheckEnabled;

    public FeatureFlagService(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Updates a feature flag value in cache and Redis.
     */
    public void updateFlag(String flagKey, Object value) {
        logger.info("Updating feature flag: key={}, value={}", flagKey, value);
        
        // Update local cache
        localCache.put(flagKey, value);
        
        // Update Redis with TTL
        try {
            String redisKey = FLAG_KEY_PREFIX + flagKey;
            redisTemplate.opsForValue().set(redisKey, value, FLAG_TTL);
            logger.info("Feature flag {} updated in Redis and local cache", flagKey);
        } catch (Exception e) {
            logger.error("Failed to update feature flag {} in Redis", flagKey, e);
        }
    }

    /**
     * Gets a feature flag value, checking local cache first, then Redis, then defaults.
     */
    public boolean isEnabled(String flagKey) {
        // Check local cache first
        if (localCache.containsKey(flagKey)) {
            return Boolean.TRUE.equals(localCache.get(flagKey));
        }
        
        // Check Redis
        try {
            String redisKey = FLAG_KEY_PREFIX + flagKey;
            Object value = redisTemplate.opsForValue().get(redisKey);
            if (value != null) {
                boolean enabled = Boolean.TRUE.equals(value);
                localCache.put(flagKey, enabled);
                return enabled;
            }
        } catch (Exception e) {
            logger.warn("Failed to retrieve feature flag {} from Redis", flagKey, e);
        }
        
        // Fall back to configured defaults
        return getDefaultValue(flagKey);
    }

    /**
     * Gets the default value for a feature flag from configuration.
     */
    private boolean getDefaultValue(String flagKey) {
        return switch (flagKey) {
            case "FEAT_LOYALTY_TIER_ACCELERATION" -> tierAccelerationEnabled;
            case "FEAT_LOYALTY_BONUS_CAMPAIGNS" -> bonusCampaignsEnabled;
            case "SAFE_LOYALTY_FRAUD_RISK_CHECK" -> fraudRiskCheckEnabled;
            default -> false;
        };
    }

    /**
     * Clears the local cache for a specific flag.
     */
    public void invalidateFlag(String flagKey) {
        localCache.remove(flagKey);
        logger.info("Invalidated local cache for feature flag: {}", flagKey);
    }

    /**
     * Clears all cached flags.
     */
    public void invalidateAll() {
        localCache.clear();
        logger.info("Cleared all feature flag local cache");
    }
}
