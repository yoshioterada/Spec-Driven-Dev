package com.skishop.platform.cart.event.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.event.inbound.FeatureFlagUpdatedEvent;
import com.skishop.platform.cart.service.FeatureFlagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Listener for FeatureFlag.Updated events.
 * Spec: §2.3.1 - Refreshes feature toggles, alters checkout workflows
 * 
 * In production, this would be annotated with @ServiceBusListener
 */
@Component
public class FeatureFlagUpdatedListener {
    
    private static final Logger log = LoggerFactory.getLogger(FeatureFlagUpdatedListener.class);
    
    private final FeatureFlagService featureFlagService;
    private final ObjectMapper objectMapper;
    
    public FeatureFlagUpdatedListener(
            FeatureFlagService featureFlagService,
            ObjectMapper objectMapper) {
        this.featureFlagService = featureFlagService;
        this.objectMapper = objectMapper;
    }
    
    /**
     * Handle FeatureFlag.Updated event.
     * Updates local feature flag cache.
     * 
     * @ServiceBusListener annotation would be added in production:
     * @ServiceBusListener(destination = "platform.config.v1", containerFactory = "serviceBusContainerFactory")
     */
    public void handleFeatureFlagUpdated(String messageBody) {
        try {
            FeatureFlagUpdatedEvent event = objectMapper.readValue(
                messageBody, FeatureFlagUpdatedEvent.class);
            
            log.info("Processing FeatureFlag.Updated: {} = {}", event.flagKey(), event.value());
            
            featureFlagService.updateFlag(event.flagKey(), event.value());
            
        } catch (Exception e) {
            log.error("Failed to process feature flag updated event", e);
            throw new RuntimeException("Event processing failed", e);
        }
    }
}
