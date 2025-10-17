package com.skishop.platform.sales.infrastructure.messaging.listener;

import com.skishop.platform.sales.domain.event.inbound.FeatureFlagUpdatedEvent;
import com.skishop.platform.sales.infrastructure.featureflag.FeatureFlagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Listens for FeatureFlag.Updated events.
 * Spec §2.3.1, Item #9 - Handle feature flag updates.
 * 
 * Updates local flag cache when flags change remotely.
 */
@Component
public class FeatureFlagEventListener {
    
    private static final Logger log = LoggerFactory.getLogger(FeatureFlagEventListener.class);
    
    private final FeatureFlagService featureFlagService;
    
    public FeatureFlagEventListener(FeatureFlagService featureFlagService) {
        this.featureFlagService = featureFlagService;
    }
    
    /**
     * Handle FeatureFlag.Updated event.
     * 
     * @ServiceBusListener annotation would be added in production:
     * @ServiceBusListener(destination = "featureflag.updated.v1", containerFactory = "serviceBusContainerFactory")
     */
    public void handleFeatureFlagUpdated(FeatureFlagUpdatedEvent event) {
        log.info("Processing FeatureFlag.Updated event: {} = {}", event.flagName(), event.enabled());
        
        try {
            featureFlagService.updateFlag(event.flagName(), event.enabled());
            log.info("Feature flag {} updated successfully", event.flagName());
        } catch (Exception e) {
            log.error("Failed to update feature flag: {}", event.flagName(), e);
            throw new RuntimeException("Feature flag update failed", e);
        }
    }
}
