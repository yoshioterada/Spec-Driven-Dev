package com.skishop.platform.product.infrastructure.backfill;

import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.port.in.ProductSyncInboundPort;
import com.skishop.platform.product.infrastructure.sync.CatalogProductClientException;
import com.skishop.platform.product.infrastructure.sync.CatalogProductRestClient;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.RunIdIncrementer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@EnableBatchProcessing
@ConditionalOnProperty(prefix = "inventory.product.module", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "inventory.feature-flags", name = "product-projection-enabled", havingValue = "true")
public class ProductBackfillJobConfiguration {

    @Bean
    public Job productCatalogBackfillJob(JobRepository jobRepository, Step productCatalogBackfillStep) {
        return new JobBuilder("productCatalogBackfillJob", jobRepository)
                .incrementer(new RunIdIncrementer())
                .start(productCatalogBackfillStep)
                .build();
    }

    @Bean
    public Step productCatalogBackfillStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            CatalogProductPageItemReader catalogProductPageItemReader,
            ItemWriter<CatalogProductPayload> productCatalogItemWriter,
            InventoryCatalogClientProperties properties) {
        return new StepBuilder("productCatalogBackfillStep", jobRepository)
                .<CatalogProductPayload, CatalogProductPayload>chunk(properties.backfillPageSize(), transactionManager)
                .reader(catalogProductPageItemReader)
                .writer(productCatalogItemWriter)
                .faultTolerant()
                .retryLimit(3)
                .retry(CatalogProductClientException.class)
                .build();
    }

    @Bean
    @StepScope
    public CatalogProductPageItemReader catalogProductPageItemReader(
            CatalogProductRestClient restClient,
            InventoryCatalogClientProperties properties,
            MeterRegistry meterRegistry) {
        return new CatalogProductPageItemReader(restClient, properties, meterRegistry);
    }

    @Bean
    @StepScope
    public ItemWriter<CatalogProductPayload> productCatalogItemWriter(
            ProductSyncInboundPort productSyncInboundPort,
            Clock systemClock,
            MeterRegistry meterRegistry) {
        return new ProductCatalogItemWriter(productSyncInboundPort, systemClock, meterRegistry);
    }
}
