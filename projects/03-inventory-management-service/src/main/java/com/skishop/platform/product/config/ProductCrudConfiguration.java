package com.skishop.platform.product.config;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.application.OutboxService;
import com.skishop.platform.inventory.config.InventoryMessagingProperties;
import com.skishop.platform.product.application.port.in.ProductCommandInboundPort;
import com.skishop.platform.product.application.port.in.ProductQueryInboundPort;
import com.skishop.platform.product.application.port.out.CatalogCommandGateway;
import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.application.service.ProductAggregateMapper;
import com.skishop.platform.product.application.service.ProductCommandService;
import com.skishop.platform.product.domain.validation.ProductValidator;
import com.skishop.platform.product.infrastructure.messaging.LoggingCatalogCommandGateway;
import com.skishop.platform.product.infrastructure.messaging.ServiceBusCatalogCommandGateway;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import com.skishop.platform.product.application.service.ProductQueryService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

@Configuration
@ConditionalOnProperty(prefix = "inventory.product.module", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "inventory.feature-flags", name = "product-crud-enabled", havingValue = "true")
public class ProductCrudConfiguration {

    @Bean
    public ProductAggregateMapper productAggregateMapper(
            ProductJpaRepository productRepository,
            ProductVariantJpaRepository variantRepository,
            ProductImageJpaRepository imageRepository,
            ProductTagJpaRepository tagRepository,
            ProductAdditionalSpecJpaRepository specRepository,
            BrandJpaRepository brandRepository,
            CategoryJpaRepository categoryRepository) {
        return new ProductAggregateMapper(
                productRepository,
                variantRepository,
                imageRepository,
                tagRepository,
                specRepository,
                brandRepository,
                categoryRepository);
    }

    @Bean
    @ConditionalOnProperty(prefix = "inventory.messaging", name = "enabled", havingValue = "true")
    public CatalogCommandGateway serviceBusCatalogCommandGateway(
            ServiceBusClientBuilder serviceBusClientBuilder,
            InventoryMessagingProperties messagingProperties,
            ObjectMapper objectMapper) {
        return new ServiceBusCatalogCommandGateway(serviceBusClientBuilder, messagingProperties, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean(CatalogCommandGateway.class)
    public CatalogCommandGateway loggingCatalogCommandGateway() {
        return new LoggingCatalogCommandGateway();
    }

    @Bean
    public ProductCommandInboundPort productCommandInboundPort(
            ProductValidator validator,
            ProductJpaRepository productRepository,
            ProductVariantJpaRepository variantRepository,
            ProductImageJpaRepository imageRepository,
            ProductTagJpaRepository tagRepository,
            ProductAdditionalSpecJpaRepository specRepository,
            OutboxService outboxService,
            ProductAggregateMapper aggregateMapper,
            ProductCachePort productCachePort,
            CatalogCommandGateway catalogCommandGateway) {
        return new ProductCommandService(
                validator,
                productRepository,
                variantRepository,
                imageRepository,
                tagRepository,
                specRepository,
                outboxService,
                aggregateMapper,
                productCachePort,
                catalogCommandGateway);
    }

    @Bean
    public ProductQueryInboundPort productQueryInboundPort(
            ProductAggregateMapper aggregateMapper,
            @Qualifier("productEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        EntityManager entityManager = SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
        return new ProductQueryService(aggregateMapper, entityManager);
    }
}
