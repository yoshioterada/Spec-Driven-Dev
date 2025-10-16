package com.skishop.platform.product.config;

import com.skishop.platform.product.api.ProductReadFacade;
import com.skishop.platform.product.application.backfill.ProductBackfillJobCoordinator;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;
import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.application.port.out.ProductProjectionPort;
import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.product.application.service.ProductReadFacadeImpl;
import com.skishop.platform.product.application.service.ProductSyncService;
import com.skishop.platform.product.infrastructure.cache.RedisProductCacheAdapter;
import com.skishop.platform.product.infrastructure.persistence.ProductProjectionPersistenceAdapter;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductProjectionAuditRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.SyncCheckpointJpaRepository;
import com.skishop.platform.product.infrastructure.sync.CatalogProductRestClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;

@Configuration
@ConditionalOnProperty(prefix = "inventory.product.module", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "inventory.feature-flags", name = "product-projection-enabled", havingValue = "true")
public class ProductModuleConfiguration {

    @Bean
    public ProductCachePort productCachePort(CacheManager cacheManager) {
        return new RedisProductCacheAdapter(cacheManager);
    }

    @Bean
    public ProductProjectionPort productProjectionPort(ProductJpaRepository productRepository, ProductCachePort cachePort) {
        return new ProductProjectionPersistenceAdapter(productRepository, cachePort);
    }

    @Bean(destroyMethod = "shutdown")
    public ScheduledExecutorService catalogProductClientScheduler(InventoryCatalogClientProperties catalogClientProperties) {
        int poolSize = Math.max(2, catalogClientProperties.schedulerPoolSize());
        return Executors.newScheduledThreadPool(poolSize, new NamedThreadFactory("catalog-product-client-"));
    }

    @Bean
    public CatalogProductRestClient catalogProductRestClient(
            RestClient.Builder restClientBuilder,
            InventoryCatalogClientProperties catalogClientProperties,
            CircuitBreakerRegistry circuitBreakerRegistry,
            RetryRegistry retryRegistry,
            TimeLimiterRegistry timeLimiterRegistry,
            BulkheadRegistry bulkheadRegistry,
            ScheduledExecutorService catalogProductClientScheduler) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutMillis = (int) catalogClientProperties.requestTimeout().toMillis();
        requestFactory.setConnectTimeout(timeoutMillis);
        requestFactory.setReadTimeout(timeoutMillis);

        RestClient restClient = restClientBuilder
                .requestFactory(requestFactory)
                .baseUrl(catalogClientProperties.baseUrl())
                .build();

        return new CatalogProductRestClient(
                restClient,
                catalogClientProperties,
                circuitBreakerRegistry.circuitBreaker("catalogProductClient"),
                retryRegistry.retry("catalogProductClient"),
                timeLimiterRegistry.timeLimiter("catalogProductClient"),
                bulkheadRegistry.bulkhead("catalogProductClient"),
                catalogProductClientScheduler);
    }

    @Bean
    public ProductSyncService productSyncService(
            BrandJpaRepository brandRepository,
            CategoryJpaRepository categoryRepository,
            ProductJpaRepository productRepository,
            ProductVariantJpaRepository variantRepository,
            ProductImageJpaRepository imageRepository,
            ProductTagJpaRepository tagRepository,
            ProductAdditionalSpecJpaRepository additionalSpecRepository,
            SyncCheckpointJpaRepository checkpointRepository,
            ProductProjectionAuditRepository auditRepository,
            ProductCachePort cachePort,
            ObjectMapper objectMapper,
        MeterRegistry meterRegistry,
        ObservationRegistry observationRegistry,
        @Qualifier("productTransactionManager") PlatformTransactionManager transactionManager,
            Clock systemClock,
            ApplicationEventPublisher eventPublisher) {
        return new ProductSyncService(
                brandRepository,
                categoryRepository,
                productRepository,
                variantRepository,
                imageRepository,
                tagRepository,
                additionalSpecRepository,
                checkpointRepository,
                auditRepository,
                cachePort,
                objectMapper,
                meterRegistry,
                observationRegistry,
                transactionManager,
                systemClock,
                eventPublisher);
    }

    @Bean
    @Primary
    public ProductSyncInboundPort productSyncInboundPort(ProductSyncService productSyncService) {
        return productSyncService;
    }

    @Bean
    public ProductReadFacade productReadFacade(ProductProjectionPort productProjectionPort) {
        return new ProductReadFacadeImpl(productProjectionPort);
    }

    @Bean
    public ProductBackfillJobCoordinator productBackfillJobCoordinator(
            JobLauncher jobLauncher,
            JobExplorer jobExplorer,
            @Qualifier("productCatalogBackfillJob") Job productCatalogBackfillJob,
            Clock systemClock,
            MeterRegistry meterRegistry) {
        return new ProductBackfillJobCoordinator(jobLauncher, jobExplorer, productCatalogBackfillJob, systemClock, meterRegistry);
    }

    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }

    private static final class NamedThreadFactory implements ThreadFactory {

        private final String prefix;
        private final AtomicInteger counter = new AtomicInteger(0);

        private NamedThreadFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable);
            thread.setName(prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
