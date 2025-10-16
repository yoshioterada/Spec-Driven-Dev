package com.skishop.platform.product.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.product.application.backfill.CatalogSnapshotRequestedEvent;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogBrand;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogCategory;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogImage;
import com.skishop.platform.product.application.model.CatalogProductPayload.CatalogVariant;
import com.skishop.platform.product.application.model.ProductSyncMetadata;
import com.skishop.platform.product.application.model.ProductSyncResult;
import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.infrastructure.persistence.entity.BrandEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.CategoryEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductProjectionAuditRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.SyncCheckpointJpaRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class ProductSyncServiceTest {

    @Mock
    private BrandJpaRepository brandRepository;

    @Mock
    private CategoryJpaRepository categoryRepository;

    @Mock
    private ProductJpaRepository productRepository;

    @Mock
    private ProductVariantJpaRepository variantRepository;

    @Mock
    private ProductImageJpaRepository imageRepository;

    @Mock
    private ProductTagJpaRepository tagRepository;

    @Mock
    private ProductAdditionalSpecJpaRepository additionalSpecRepository;

    @Mock
    private SyncCheckpointJpaRepository checkpointRepository;

    @Mock
    private ProductProjectionAuditRepository auditRepository;

    @Mock
    private ProductCachePort cachePort;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private ProductSyncService service;
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final ObservationRegistry observationRegistry = ObservationRegistry.create();
    private final Clock clock = Clock.fixed(Instant.parse("2025-01-05T10:15:30Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        service = new ProductSyncService(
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
                new ObjectMapper(),
                meterRegistry,
                observationRegistry,
        new NoOpTransactionManager(),
        clock,
        eventPublisher);
    }

    @Test
    void syncProduct_createsNewHierarchyAndEvictsCache() {
        UUID productId = UUID.randomUUID();
        UUID brandId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(clock);

        when(brandRepository.findById(brandId)).thenReturn(Optional.empty());
        when(categoryRepository.findById(categoryId)).thenReturn(Optional.empty());
        when(productRepository.findById(productId)).thenReturn(Optional.empty());
        when(productRepository.save(any(ProductEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CatalogBrand brand = new CatalogBrand(brandId, "Atomic", "desc", "AT", null, null, true, true, now, now, 1L, "brand-check");
        CatalogCategory category = new CatalogCategory(categoryId, "Skis", null, null, "/skis", 1, 0, true, null, now, now, 2L, "cat-check");
        CatalogVariant variant = new CatalogVariant(UUID.randomUUID(), "length", "170", "SKU-170", BigDecimal.ZERO, true, 5, now, now, "variant-check");
        CatalogImage image = new CatalogImage(UUID.randomUUID(), "https://cdn.example/skis.jpg", "Ski", "hero", 1, true, "etag", now, now, "image-check");

        CatalogProductPayload payload = new CatalogProductPayload(
                productId,
                "SKU-123",
                "Racer 170",
                "High performance ski",
                "Race",
                brand,
                category,
                true,
                false,
                false,
                false,
                "PUBLISHED",
                "wood",
                "ALPINE",
                "ADVANCED",
                "170cm",
                "90mm",
                "1500g",
                "18m",
                "MEDIUM",
                new BigDecimal("599.99"),
                new BigDecimal("549.99"),
                new BigDecimal("300.00"),
                10L,
                50L,
                now,
                null,
                3L,
                now,
                now,
                "product-check",
                List.of(variant),
                List.of(image),
                List.of("all-mountain"),
                Map.of("terrain", "all-mountain"));

        ProductSyncMetadata metadata = new ProductSyncMetadata("CATALOG", "EVENT", "event-1", "trace-1", "corr-1", now);

        ProductSyncResult result = service.syncProduct(payload, metadata);

        assertThat(result.outcome()).isEqualTo(ProductSyncResult.SyncOutcome.CREATED);

        ArgumentCaptor<ProductEntity> productCaptor = ArgumentCaptor.forClass(ProductEntity.class);
        verify(productRepository).save(productCaptor.capture());
        ProductEntity savedProduct = productCaptor.getValue();
        assertThat(savedProduct.getSku()).isEqualTo("SKU-123");
        assertThat(savedProduct.getBrandId()).isEqualTo(brandId);
        assertThat(savedProduct.getCategoryId()).isEqualTo(categoryId);

        verify(variantRepository).deleteAllByProductId(productId);
        verify(variantRepository).saveAll(any());
        verify(imageRepository).saveAll(any());
        verify(tagRepository).saveAll(any());
        verify(additionalSpecRepository).saveAll(any());
        verify(cachePort).evictBySku("SKU-123");
    }

    @Test
    void handleCatalogSnapshot_publishesEvent() {
        service.handleCatalogSnapshot();
        verify(eventPublisher).publishEvent(any(CatalogSnapshotRequestedEvent.class));
    }

    @Test
    void syncProduct_skipsChildRebuildWhenChecksumMatches() {
        UUID productId = UUID.randomUUID();
        UUID brandId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(clock);

        BrandEntity brandEntity = new BrandEntity();
        brandEntity.setId(brandId);
        brandEntity.setName("Atomic");
        brandEntity.setChecksum("brand-check");
        brandEntity.setActive(true);
        brandEntity.setCreatedAt(now);
        when(brandRepository.findById(brandId)).thenReturn(Optional.of(brandEntity));

        CategoryEntity categoryEntity = new CategoryEntity();
        categoryEntity.setId(categoryId);
        categoryEntity.setName("Skis");
        categoryEntity.setPath("/skis");
        categoryEntity.setLevel(1);
        categoryEntity.setChecksum("cat-check");
        categoryEntity.setActive(true);
        categoryEntity.setCreatedAt(now);
        when(categoryRepository.findById(categoryId)).thenReturn(Optional.of(categoryEntity));

        ProductEntity existing = new ProductEntity();
        existing.setId(productId);
        existing.setBrandId(brandId);
        existing.setCategoryId(categoryId);
        existing.setSku("SKU-123");
        existing.setName("Racer 170");
        existing.setPublishStatus("PUBLISHED");
        existing.setActive(true);
        existing.setFeatured(false);
        existing.setShadowCopy(false);
        existing.setDiscontinued(false);
        existing.setMaterial("wood");
        existing.setSkiType("ALPINE");
        existing.setDifficultyLevel("ADVANCED");
        existing.setBasePrice(new BigDecimal("599.99"));
        existing.setSalesCount(0L);
        existing.setViewCount(0L);
        existing.setCatalogVersion(3L);
        existing.setChecksum("product-check");
        existing.setIngestedAt(now);
        existing.setLastSyncedAt(now);
        existing.setCreatedAt(now);
        when(productRepository.findById(productId)).thenReturn(Optional.of(existing));
        when(productRepository.save(any(ProductEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CatalogBrand brand = new CatalogBrand(brandId, "Atomic", "desc", "AT", null, null, true, true, now, now, 1L, "brand-check");
        CatalogCategory category = new CatalogCategory(categoryId, "Skis", null, null, "/skis", 1, 0, true, null, now, now, 2L, "cat-check");
        CatalogProductPayload payload = new CatalogProductPayload(
                productId,
                "SKU-123",
                "Racer 170",
                "High performance ski",
                "Race",
                brand,
                category,
                true,
                false,
                false,
                false,
                "PUBLISHED",
                "wood",
                "ALPINE",
                "ADVANCED",
                "170cm",
                "90mm",
                "1500g",
                "18m",
                "MEDIUM",
                new BigDecimal("599.99"),
                new BigDecimal("549.99"),
                new BigDecimal("300.00"),
                10L,
                50L,
                now,
                null,
                3L,
                now,
                now,
                "product-check",
                List.of(),
                List.of(),
                List.of(),
                Map.of());

        ProductSyncMetadata metadata = new ProductSyncMetadata("CATALOG", "EVENT", "event-2", "trace-2", "corr-2", now);

        ProductSyncResult result = service.syncProduct(payload, metadata);

        assertThat(result.outcome()).isEqualTo(ProductSyncResult.SyncOutcome.NO_CHANGE);
        verify(variantRepository, never()).deleteAllByProductId(productId);
        verify(imageRepository, never()).deleteAllByProductId(productId);
        verify(tagRepository, never()).deleteAllByProductId(productId);
        verify(additionalSpecRepository, never()).deleteAllByProductId(productId);
        verify(cachePort).evictBySku("SKU-123");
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
