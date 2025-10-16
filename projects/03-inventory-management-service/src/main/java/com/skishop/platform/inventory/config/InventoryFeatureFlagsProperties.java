package com.skishop.platform.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "inventory.feature-flags")
public record InventoryFeatureFlagsProperties(
    boolean priorityRulesEnabled,
    boolean productProjectionEnabled,
    boolean productCrudEnabled,
    boolean bundleAvailabilityInactiveBlockEnabled
) {

    public InventoryFeatureFlagsProperties {
        // No-op; defaults handled by configuration binding.
    }
}
