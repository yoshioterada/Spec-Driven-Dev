package com.skishop.platform.inventory.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "inventory.catalog")
public record InventoryCatalogClientProperties(
        @NotBlank String baseUrl,
        @NotBlank String include,
        @NotNull @DefaultValue("100") Integer backfillPageSize,
        @NotNull @DefaultValue("PT2S") Duration requestTimeout,
        @NotNull @DefaultValue("4") Integer schedulerPoolSize) {

    public URI baseUri() {
        return URI.create(baseUrl);
    }
}
