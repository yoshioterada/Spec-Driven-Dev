package com.skishop.platform.cart.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Feature flag service for controlling experimental features and progressive rollouts.
 * In production, this would integrate with Azure App Configuration.
 * For now, uses in-memory storage with event-driven updates.
 * 
 * Spec: §1.2 - Feature flags for multi-tender, fraud scoring, chaos toggles
 */
@Service
public class FeatureFlagService {
    
    private static final Logger log = LoggerFactory.getLogger(FeatureFlagService.class);
    
    // In-memory flag storage (would be backed by Azure App Config in production)
    private final Map<String, Boolean> flags = new ConcurrentHashMap<>();
    
    // Default flag values from spec
    public static final String FEAT_CART_MULTI_TENDER = "FEAT_CART_MULTI_TENDER";
    public static final String SAFE_CART_FRAUD_SCORE_CHECKOUT = "SAFE_CART_FRAUD_SCORE_CHECKOUT";
    public static final String FEAT_CART_ABANDONED_RECOVERY = "FEAT_CART_ABANDONED_RECOVERY";
    public static final String OPS_CART_FORCE_INVENTORY_CHECK = "OPS_CART_FORCE_INVENTORY_CHECK";
    
    public FeatureFlagService() {
        // Initialize with default values
        flags.put(FEAT_CART_MULTI_TENDER, false);
        flags.put(SAFE_CART_FRAUD_SCORE_CHECKOUT, false);
        flags.put(FEAT_CART_ABANDONED_RECOVERY, true);
        flags.put(OPS_CART_FORCE_INVENTORY_CHECK, false);
        
        log.info("Feature flag service initialized with default values");
    }
    
    /**
     * Check if a feature flag is enabled.
     * 
     * @param flagKey The flag key to check
     * @return true if enabled, false otherwise (defaults to false for unknown flags)
     */
    public boolean isEnabled(String flagKey) {
        return flags.getOrDefault(flagKey, false);
    }
    
    /**
     * Update a feature flag value.
     * Called by event listeners when FeatureFlag.Updated events are received.
     * 
     * @param flagKey The flag key to update
     * @param enabled The new enabled state
     */
    public void updateFlag(String flagKey, boolean enabled) {
        boolean previousValue = flags.getOrDefault(flagKey, false);
        flags.put(flagKey, enabled);
        
        if (previousValue != enabled) {
            log.info("Feature flag updated: {} = {} (was: {})", flagKey, enabled, previousValue);
        }
    }
    
    /**
     * Check if multi-tender payment is enabled.
     * Spec: §1.2 - Guards multi-tender branches
     */
    public boolean isMultiTenderEnabled() {
        return isEnabled(FEAT_CART_MULTI_TENDER);
    }
    
    /**
     * Check if fraud score checkout validation is enabled.
     * Spec: §1.2 - Guards fraud scoring
     */
    public boolean isFraudScoringEnabled() {
        return isEnabled(SAFE_CART_FRAUD_SCORE_CHECKOUT);
    }
    
    /**
     * Check if abandoned cart recovery is enabled.
     */
    public boolean isAbandonedRecoveryEnabled() {
        return isEnabled(FEAT_CART_ABANDONED_RECOVERY);
    }
    
    /**
     * Check if forced inventory check is enabled.
     */
    public boolean isForceInventoryCheckEnabled() {
        return isEnabled(OPS_CART_FORCE_INVENTORY_CHECK);
    }
    
    /**
     * Get all current flag values (for monitoring/debugging).
     */
    public Map<String, Boolean> getAllFlags() {
        return Map.copyOf(flags);
    }
}
