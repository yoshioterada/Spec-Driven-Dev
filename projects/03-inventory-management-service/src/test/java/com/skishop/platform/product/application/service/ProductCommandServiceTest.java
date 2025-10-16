package com.skishop.platform.product.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.skishop.platform.inventory.application.OutboxService;
import com.skishop.platform.product.application.model.ProductCatalogCommand;
import com.skishop.platform.product.application.model.ProductDraft;
import com.skishop.platform.product.application.model.ProductOperationContext;
import com.skishop.platform.product.application.port.out.CatalogCommandGateway;
import com.skishop.platform.product.application.port.out.ProductCachePort;
import com.skishop.platform.product.domain.event.ProductDeactivatedEvent;
import com.skishop.platform.product.domain.event.ProductUpdatedEvent;
import com.skishop.platform.product.domain.exception.ProductConflictException;
import com.skishop.platform.product.domain.model.ProductAggregate;
import com.skishop.platform.product.domain.model.ProductAggregate.BrandSummary;
import com.skishop.platform.product.domain.model.ProductAggregate.CategorySummary;
import com.skishop.platform.product.domain.model.PublishStatus;
import com.skishop.platform.product.domain.validation.ProductValidator;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import java.math.BigDecimal;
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

@ExtendWith(MockitoExtension.class)
class ProductCommandServiceTest {

    @Mock
    private ProductValidator validator;

    @Mock
    private ProductJpaRepository productRepository;

    @Mock
    private ProductVariantJpaRepository variantRepository;

    @Mock
    private ProductImageJpaRepository imageRepository;

    @Mock
    private ProductTagJpaRepository tagRepository;

    @Mock
    private ProductAdditionalSpecJpaRepository specRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private ProductAggregateMapper aggregateMapper;

    @Mock
    private ProductCachePort cachePort;

    @Mock
    private CatalogCommandGateway catalogCommandGateway;

    private ProductCommandService service;

    @BeforeEach
    void setUp() {
        service = new ProductCommandService(
                validator,
                productRepository,
                variantRepository,
                imageRepository,
                tagRepository,
                specRepository,
                outboxService,
                aggregateMapper,
                cachePort,
                catalogCommandGateway);
    }

    @Test
    void updateProduct_emitsChangeSetAndCatalogCommand_whenVersionMatches() {
        UUID productId = UUID.randomUUID();
        UUID brandId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        ProductEntity entity = baselineEntity(productId, brandId, categoryId, "OLD-SKU", "Old Name", PublishStatus.DRAFT);
        entity.setVersion(5);

        ProductAggregate beforeAggregate = aggregate(
                productId,
                "OLD-SKU",
                "Old Name",
                PublishStatus.DRAFT,
                true,
                false,
                null,
                5);
        ProductAggregate afterAggregate = aggregate(
                productId,
                "NEW-SKU",
                "New Name",
                PublishStatus.PUBLISHED,
                true,
                false,
                null,
                6);

        ProductDraft draft = new ProductDraft(
                "NEW-SKU",
                "New Name",
                "desc",
                "short",
                brandId,
                categoryId,
                PublishStatus.PUBLISHED,
                true,
                false,
                false,
                false,
                "material",
                "ski",
                "intermediate",
                "170",
                "85",
                "1800g",
                "17m",
                "medium",
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(90),
                BigDecimal.valueOf(60),
                2L,
                OffsetDateTime.parse("2025-01-02T00:00:00Z"),
                null,
                List.of(),
                List.of(),
                List.of(),
                Map.of());

        when(productRepository.findById(productId)).thenReturn(Optional.of(entity));
        when(aggregateMapper.requireById(productId)).thenReturn(beforeAggregate, afterAggregate);
        when(variantRepository.findByProductId(productId)).thenReturn(List.of());
        when(imageRepository.findByProductIdOrderBySortOrderAsc(productId)).thenReturn(List.of());
        when(productRepository.save(any(ProductEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ProductOperationContext context = new ProductOperationContext(
                Optional.of("corr"),
                Optional.of("trace"),
                Optional.of("actor"),
                Optional.of("idem"),
                Optional.of(5L));

        ProductAggregate result = service.updateProduct(productId, draft, context);

        assertThat(result).isSameAs(afterAggregate);
        assertThat(entity.getSku()).isEqualTo("NEW-SKU");
        verify(validator).validateForUpdate(productId, draft);
        verify(tagRepository).deleteAllByProductId(productId);
        verify(specRepository).deleteAllByProductId(productId);
        verify(cachePort).evictBySkus(List.of("OLD-SKU", "NEW-SKU"));
        verify(cachePort).evictSearchResults();
        verify(cachePort, never()).evictBySku(anyString());

        ArgumentCaptor<Object> eventCaptor = ArgumentCaptor.forClass(Object.class);
        verify(outboxService).enqueue(
                eq("Product"),
                eq(productId.toString()),
                eq("Inventory.Product.Updated"),
                eventCaptor.capture(),
                eq("corr"),
                eq("trace"));
        assertThat(eventCaptor.getValue()).isInstanceOf(ProductUpdatedEvent.class);
        ProductUpdatedEvent event = (ProductUpdatedEvent) eventCaptor.getValue();
        assertThat(event.source()).isEqualTo("INVENTORY");
        assertThat(event.changeSet().updatedFields()).contains("sku", "name", "publishStatus");

        ArgumentCaptor<ProductCatalogCommand> commandCaptor = ArgumentCaptor.forClass(ProductCatalogCommand.class);
        verify(catalogCommandGateway).send(commandCaptor.capture());
        ProductCatalogCommand command = commandCaptor.getValue();
        assertThat(command.commandType()).isEqualTo(ProductCatalogCommand.CommandType.UPDATE);
        assertThat(command.changeSet().updatedFields()).contains("sku", "name", "publishStatus");
        assertThat(command.correlationId()).isEqualTo("corr");
        assertThat(command.traceId()).isEqualTo("trace");
    }

    @Test
    void updateProduct_throwsConflict_whenVersionMismatch() {
        UUID productId = UUID.randomUUID();
        UUID brandId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        ProductEntity entity = baselineEntity(productId, brandId, categoryId, "OLD-SKU", "Old Name", PublishStatus.DRAFT);
        entity.setVersion(5);

        ProductDraft draft = new ProductDraft(
                "NEW-SKU",
                "New Name",
                "desc",
                "short",
                brandId,
                categoryId,
                PublishStatus.PUBLISHED,
                true,
                false,
                false,
                false,
                "material",
                "ski",
                "intermediate",
                "170",
                "85",
                "1800g",
                "17m",
                "medium",
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(90),
                BigDecimal.valueOf(60),
                2L,
                OffsetDateTime.parse("2025-01-02T00:00:00Z"),
                null,
                List.of(),
                List.of(),
                List.of(),
                Map.of());

        when(productRepository.findById(productId)).thenReturn(Optional.of(entity));

        ProductOperationContext context = new ProductOperationContext(
                Optional.of("corr"),
                Optional.of("trace"),
                Optional.of("actor"),
                Optional.of("idem"),
                Optional.of(4L));

        assertThatThrownBy(() -> service.updateProduct(productId, draft, context))
                .isInstanceOf(ProductConflictException.class)
                .hasMessageContaining("expected=4, actual=5");

        verifyNoInteractions(validator);
        verifyNoInteractions(aggregateMapper);
        verifyNoInteractions(outboxService);
        verifyNoInteractions(catalogCommandGateway);
        verify(cachePort, never()).evictBySku(anyString());
    }

    @Test
    void deleteProduct_softDeletesAndEmitsDeactivationEvents() {
        UUID productId = UUID.randomUUID();
        UUID brandId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        ProductEntity entity = baselineEntity(productId, brandId, categoryId, "SKU-1", "Product", PublishStatus.PUBLISHED);
        entity.setVersion(3);

        ProductAggregate beforeAggregate = aggregate(
                productId,
                "SKU-1",
                "Product",
                PublishStatus.PUBLISHED,
                true,
                false,
                null,
                3);
        OffsetDateTime deactivatedAt = OffsetDateTime.of(2025, 2, 1, 12, 0, 0, 0, ZoneOffset.UTC);
        ProductAggregate afterAggregate = aggregate(
                productId,
                "SKU-1",
                "Product",
                PublishStatus.DISCONTINUED,
                false,
                true,
                deactivatedAt,
                4);

        when(productRepository.findById(productId)).thenReturn(Optional.of(entity));
        when(aggregateMapper.requireById(productId)).thenReturn(beforeAggregate, afterAggregate);
        when(productRepository.save(any(ProductEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ProductOperationContext context = new ProductOperationContext(
                Optional.of("corr"),
                Optional.of("trace"),
                Optional.of("actor"),
                Optional.of("idem"),
                Optional.of(3L));

        service.deleteProduct(productId, context);

        assertThat(entity.isActive()).isFalse();
        assertThat(entity.isDiscontinued()).isTrue();
        assertThat(entity.getPublishStatus()).isEqualTo(PublishStatus.DISCONTINUED.name());
        assertThat(entity.getDiscontinuedAt()).isNotNull();

        verify(productRepository).save(any(ProductEntity.class));
        verify(variantRepository, never()).deleteAllByProductId(productId);
        verify(imageRepository, never()).deleteAllByProductId(productId);
        verify(tagRepository, never()).deleteAllByProductId(productId);
        verify(specRepository, never()).deleteAllByProductId(productId);
        verify(cachePort).evictBySku("SKU-1");
        verify(cachePort).evictSearchResults();

        ArgumentCaptor<Object> eventCaptor = ArgumentCaptor.forClass(Object.class);
        verify(outboxService).enqueue(
                eq("Product"),
                eq(productId.toString()),
                eq("Inventory.Product.Deactivated"),
                eventCaptor.capture(),
                eq("corr"),
                eq("trace"));
        assertThat(eventCaptor.getValue()).isInstanceOf(ProductDeactivatedEvent.class);
        ProductDeactivatedEvent event = (ProductDeactivatedEvent) eventCaptor.getValue();
        assertThat(event.source()).isEqualTo("INVENTORY");
        assertThat(event.changeSet().updatedFields()).contains("publishStatus", "active", "discontinued");

        ArgumentCaptor<ProductCatalogCommand> commandCaptor = ArgumentCaptor.forClass(ProductCatalogCommand.class);
        verify(catalogCommandGateway).send(commandCaptor.capture());
        ProductCatalogCommand command = commandCaptor.getValue();
        assertThat(command.commandType()).isEqualTo(ProductCatalogCommand.CommandType.DEACTIVATE);
        assertThat(command.changeSet().updatedFields()).contains("publishStatus", "active", "discontinued");
        assertThat(command.correlationId()).isEqualTo("corr");
        assertThat(command.traceId()).isEqualTo("trace");
    }

    private ProductEntity baselineEntity(
            UUID productId,
            UUID brandId,
            UUID categoryId,
            String sku,
            String name,
            PublishStatus status) {
        ProductEntity entity = new ProductEntity();
        entity.setId(productId);
        entity.setSku(sku);
        entity.setName(name);
        entity.setDescription("desc");
        entity.setShortDescription("short");
        entity.setBrandId(brandId);
        entity.setCategoryId(categoryId);
        entity.setPublishStatus(status.name());
        entity.setActive(true);
        entity.setFeatured(false);
        entity.setDiscontinued(false);
        entity.setShadowCopy(false);
        entity.setBasePrice(BigDecimal.valueOf(100));
        entity.setSalePrice(BigDecimal.valueOf(90));
        entity.setCostPrice(BigDecimal.valueOf(60));
        entity.setCatalogVersion(1L);
        entity.setSalesCount(0L);
        entity.setViewCount(0L);
        entity.setSourceSystem("INVENTORY");
        OffsetDateTime now = OffsetDateTime.parse("2025-01-01T00:00:00Z");
        entity.setCreatedAt(now.minusDays(1));
        entity.setUpdatedAt(now);
        entity.setIngestedAt(now.minusHours(2));
        entity.setLastSyncedAt(now);
        return entity;
    }

    private ProductAggregate aggregate(
            UUID id,
            String sku,
            String name,
            PublishStatus status,
            boolean active,
            boolean discontinued,
            OffsetDateTime discontinuedAt,
            int version) {
        OffsetDateTime baseTime = OffsetDateTime.parse("2025-01-01T00:00:00Z");
        BrandSummary brand = new BrandSummary(UUID.randomUUID(), "Brand", true);
        CategorySummary category = new CategorySummary(UUID.randomUUID(), "Category", "Category", true, null, 1);
        return new ProductAggregate(
                id,
                sku,
                name,
                "desc",
                "short",
                brand,
                category,
                status,
                active,
                false,
                discontinued,
                false,
                "material",
                "ski",
                "intermediate",
                "170",
                "85",
                "1800g",
                "17m",
                "medium",
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(90),
                BigDecimal.valueOf(60),
                2L,
                0L,
                0L,
                status == PublishStatus.PUBLISHED ? baseTime : null,
                discontinuedAt,
                baseTime.minusDays(1),
                baseTime,
                baseTime.minusDays(2),
                baseTime.plusHours(1),
                version,
                List.of(),
                List.of(),
                List.of(),
                Map.of());
    }
}
