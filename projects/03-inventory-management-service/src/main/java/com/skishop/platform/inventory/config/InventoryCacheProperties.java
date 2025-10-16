package com.skishop.platform.inventory.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "inventory.cache")
public record InventoryCacheProperties(
        @NotNull @DefaultValue("PT5M") Duration availabilityTtl,
        @NotNull @DefaultValue("PT15M") Duration productTtl) {

    public InventoryCacheProperties {
        if (availabilityTtl == null) {
            availabilityTtl = Duration.ofMinutes(5);
        }
        if (productTtl == null) {
            productTtl = Duration.ofMinutes(15);
        }
    }
}
