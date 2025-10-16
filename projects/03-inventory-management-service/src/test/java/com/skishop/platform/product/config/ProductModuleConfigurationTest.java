package com.skishop.platform.product.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.skishop.platform.product.api.ProductReadFacade;
import com.skishop.platform.product.application.backfill.ProductBackfillJobCoordinator;
import com.skishop.platform.product.application.service.NoopProductReadFacade;
import com.skishop.platform.product.application.service.ProductReadFacadeImpl;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductProjectionAuditRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.SyncCheckpointJpaRepository;
import com.skishop.platform.product.infrastructure.sync.CatalogProductRestClient;
import com.skishop.platform.inventory.support.CacheNames;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.web.client.RestClient;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.context.ApplicationEventPublisher;
import java.time.Duration;

class ProductModuleConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withUserConfiguration(ProductModuleConfiguration.class, ProductModuleFallbackConfiguration.class)
        .withBean(CacheManager.class, () -> new ConcurrentMapCacheManager(
                CacheNames.PRODUCT_BY_SKU,
                CacheNames.PRODUCT_LIST_BY_CURSOR,
                CacheNames.INVENTORY_AVAILABILITY))
        .withBean(ObjectMapper.class, ObjectMapper::new)
        .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
    .withBean(ObservationRegistry.class, ObservationRegistry::create)
    .withBean("productTransactionManager", PlatformTransactionManager.class, NoOpTransactionManager::new)
        .withBean(ApplicationEventPublisher.class, () -> mock(ApplicationEventPublisher.class))
        .withBean(JobLauncher.class, () -> mock(JobLauncher.class))
        .withBean(JobExplorer.class, () -> mock(JobExplorer.class))
        .withBean("productCatalogBackfillJob", Job.class, () -> mock(Job.class))
        .withBean(BrandJpaRepository.class, () -> mock(BrandJpaRepository.class))
        .withBean(CategoryJpaRepository.class, () -> mock(CategoryJpaRepository.class))
        .withBean(ProductJpaRepository.class, () -> mock(ProductJpaRepository.class))
        .withBean(ProductVariantJpaRepository.class, () -> mock(ProductVariantJpaRepository.class))
        .withBean(ProductImageJpaRepository.class, () -> mock(ProductImageJpaRepository.class))
        .withBean(ProductTagJpaRepository.class, () -> mock(ProductTagJpaRepository.class))
        .withBean(ProductAdditionalSpecJpaRepository.class, () -> mock(ProductAdditionalSpecJpaRepository.class))
        .withBean(SyncCheckpointJpaRepository.class, () -> mock(SyncCheckpointJpaRepository.class))
        .withBean(ProductProjectionAuditRepository.class, () -> mock(ProductProjectionAuditRepository.class));

    @Test
    void whenModuleDisabled_noopFacadeIsExposed() {
        contextRunner.run(context -> {
            ProductReadFacade facade = context.getBean(ProductReadFacade.class);
            assertThat(facade).isInstanceOf(NoopProductReadFacade.class);
            assertThat(context).doesNotHaveBean(ProductBackfillJobCoordinator.class);
        });
    }

    @Test
    void whenModuleEnabled_productBeansAreRegistered() {
        contextRunner
            .withPropertyValues(
                "inventory.product.module.enabled=true",
                "inventory.feature-flags.product-projection-enabled=true"
            )
            .withBean(RestClient.Builder.class, RestClient::builder)
            .withBean(
                InventoryCatalogClientProperties.class,
                () -> new InventoryCatalogClientProperties(
                        "http://localhost:8083",
                        "variants,images,tags",
                        100,
            Duration.ofSeconds(2),
            4))
            .withBean(CircuitBreakerRegistry.class, CircuitBreakerRegistry::ofDefaults)
            .withBean(
                RetryRegistry.class,
                () -> RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()))
            .withBean(
                TimeLimiterRegistry.class,
                () -> TimeLimiterRegistry.of(TimeLimiterConfig.custom().timeoutDuration(Duration.ofSeconds(2)).build()))
            .withBean(
                BulkheadRegistry.class,
                () -> BulkheadRegistry.of(BulkheadConfig.custom().maxConcurrentCalls(10).maxWaitDuration(Duration.ZERO).build()))
            .run(context -> {
                ProductReadFacade facade = context.getBean(ProductReadFacade.class);
                assertThat(facade).isInstanceOf(ProductReadFacadeImpl.class);
                assertThat(context).hasSingleBean(ProductBackfillJobCoordinator.class);
                assertThat(context).hasSingleBean(CatalogProductRestClient.class);
            });
    }

    private static final class NoOpTransactionManager implements PlatformTransactionManager {

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {}

        @Override
        public void rollback(TransactionStatus status) {}
    }
}
