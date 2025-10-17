package com.skishop.platform.sales.infrastructure.featureflag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Feature flag service for runtime configuration.
 * Spec §1.2, Item #9 - Feature flag integration with Azure App Configuration.
 * 
 * Enables/disables features like split shipment, fraud checks, etc.
 * In production, this would integrate with Azure App Configuration SDK.
 */
@Service
public class FeatureFlagService {
    
    private static final Logger log = LoggerFactory.getLogger(FeatureFlagService.class);
    
    // In-memory cache of feature flags
    // In production, this would be backed by Azure App Configuration
    private final Map<String, Boolean> flagCache = new ConcurrentHashMap<>();
    
    public FeatureFlagService() {
        // Initialize default flag values
        initializeDefaults();
    }
    
    /**
     * Check if a feature flag is enabled.
     * Spec §9 - Feature flags like FEAT_ORDER_SPLIT_SHIP, SAFE_ORDER_FRAUD_CHECK.
     */
    public boolean isEnabled(String flagName) {
        Boolean value = flagCache.get(flagName);
        if (value == null) {
            log.debug("Feature flag {} not found, defaulting to false", flagName);
            return false;
        }
        return value;
    }
    
    /**
     * Check if split shipment feature is enabled.
     */
    public boolean isSplitShipmentEnabled() {
        return isEnabled("FEAT_ORDER_SPLIT_SHIP");
    }
    
    /**
     * Check if fraud check is enabled.
     */
    public boolean isFraudCheckEnabled() {
        return isEnabled("SAFE_ORDER_FRAUD_CHECK");
    }
    
    /**
     * Check if recommendation AI is enabled.
     */
    public boolean isRecommendationEnabled() {
        return isEnabled("FEAT_RECO_AI_ENABLED");
    }
    
    /**
     * Update feature flag value.
     * Called when FeatureFlag.Updated event is received.
     */
    public void updateFlag(String flagName, boolean enabled) {
        log.info("Updating feature flag: {} = {}", flagName, enabled);
        flagCache.put(flagName, enabled);
    }
    
    /**
     * Refresh all flags from remote configuration.
     * In production, this would call Azure App Configuration SDK.
     */
    public void refreshFlags() {
        log.info("Refreshing feature flags from remote configuration");
        // TODO: Integrate with Azure App Configuration SDK
        // For now, flags remain in memory
    }
    
    /**
     * Initialize default flag values.
     */
    private void initializeDefaults() {
        // Default flags - can be overridden by configuration
        flagCache.put("FEAT_ORDER_SPLIT_SHIP", false);
        flagCache.put("SAFE_ORDER_FRAUD_CHECK", true);
        flagCache.put("FEAT_RECO_AI_ENABLED", false);
        flagCache.put("OPS_RELAXED_VALIDATION", false);
        
        log.info("Initialized {} feature flags", flagCache.size());
    }
}
