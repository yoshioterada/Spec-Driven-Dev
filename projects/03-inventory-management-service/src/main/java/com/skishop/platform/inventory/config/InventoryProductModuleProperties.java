package com.skishop.platform.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "inventory.product.module")
public record InventoryProductModuleProperties(boolean enabled) {

    public InventoryProductModuleProperties {
        // No-op; Spring Boot will handle default values from configuration.
    }
}
