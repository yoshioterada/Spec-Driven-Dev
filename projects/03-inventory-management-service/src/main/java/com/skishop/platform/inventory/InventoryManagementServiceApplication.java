package com.skishop.platform.inventory;

import com.skishop.platform.inventory.config.InventoryCacheProperties;
import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.inventory.config.InventoryFeatureFlagsProperties;
import com.skishop.platform.inventory.config.InventoryMessagingProperties;
import com.skishop.platform.inventory.config.InventoryProductModuleProperties;
import com.skishop.platform.inventory.config.InventoryReservationProperties;
import com.skishop.platform.inventory.config.InventoryReplenishmentProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = {"com.skishop.platform.inventory", "com.skishop.platform.product"})
@EnableCaching
@EnableScheduling
@EnableConfigurationProperties({
    InventoryCacheProperties.class,
    InventoryFeatureFlagsProperties.class,
    InventoryProductModuleProperties.class,
    InventoryReservationProperties.class,
    InventoryMessagingProperties.class,
    InventoryReplenishmentProperties.class,
    InventoryCatalogClientProperties.class
})
@EnableJpaRepositories(basePackages = "com.skishop.platform.inventory.infrastructure.persistence.repository")
@EntityScan(basePackages = "com.skishop.platform.inventory.infrastructure.persistence.entity")
public class InventoryManagementServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryManagementServiceApplication.class, args);
    }
}
