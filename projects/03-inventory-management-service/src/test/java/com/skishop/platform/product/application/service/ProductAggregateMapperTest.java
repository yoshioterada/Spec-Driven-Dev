package com.skishop.platform.product.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.skishop.platform.product.domain.model.ProductAggregate;
import com.skishop.platform.product.domain.model.PublishStatus;
import com.skishop.platform.product.infrastructure.persistence.entity.BrandEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.CategoryEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecId;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductImageEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductTagId;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductVariantEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProductAggregateMapperTest {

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
    private BrandJpaRepository brandRepository;

    @Mock
    private CategoryJpaRepository categoryRepository;

    private ProductAggregateMapper mapper;

    private UUID productId;
    private ProductEntity product;

    @BeforeEach
    void setUp() {
        mapper = new ProductAggregateMapper(
                productRepository,
                variantRepository,
                imageRepository,
                tagRepository,
                specRepository,
                brandRepository,
                categoryRepository);

        productId = UUID.randomUUID();
        product = new ProductEntity();
        product.setId(productId);
        product.setSku("SKU-123");
        product.setName("All Mountain 170");
        product.setDescription("Versatile ski");
        product.setShortDescription("All mountain");
        product.setBrandId(UUID.randomUUID());
        product.setCategoryId(UUID.randomUUID());
        product.setPublishStatus(PublishStatus.PUBLISHED.name());
        product.setActive(true);
        product.setFeatured(true);
        product.setDiscontinued(false);
        product.setShadowCopy(false);
        product.setMaterial("Wood");
        product.setSkiType("All Mountain");
        product.setDifficultyLevel("Intermediate");
        product.setLength("170cm");
        product.setWidth("90mm");
        product.setWeight("1500g");
        product.setRadius("17m");
        product.setFlex("Medium");
        product.setBasePrice(new BigDecimal("699.00"));
        product.setSalePrice(new BigDecimal("649.00"));
        product.setCostPrice(new BigDecimal("400.00"));
        product.setCatalogVersion(1L);
        product.setSalesCount(10L);
        product.setViewCount(100L);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        product.setPublishedAt(now);
        product.setCreatedAt(now.minusDays(2));
        product.setUpdatedAt(now);
        product.setIngestedAt(now.minusDays(2));
        product.setLastSyncedAt(now);
        product.setVersion(3);
    }

    @Test
    void toAggregate_mapsEntityGraph() {
        BrandEntity brand = new BrandEntity();
        brand.setId(product.getBrandId());
        brand.setName("Nordica");
        brand.setActive(true);

        CategoryEntity category = new CategoryEntity();
        category.setId(product.getCategoryId());
        category.setName("Skis");
        category.setPath("/skis");
        category.setActive(true);
        category.setLevel(1);

        ProductVariantEntity variant = new ProductVariantEntity();
        variant.setId(UUID.randomUUID());
        variant.setProductId(productId);
        variant.setVariantType("length");
        variant.setVariantValue("170");
        variant.setSku("SKU-123-170");
        variant.setAdditionalPrice(BigDecimal.ZERO);
        variant.setDefaultVariant(true);
        variant.setStockQuantity(5);
        variant.setCreatedAt(product.getCreatedAt());
        variant.setUpdatedAt(product.getUpdatedAt());

        ProductImageEntity image = new ProductImageEntity();
        image.setId(UUID.randomUUID());
        image.setProductId(productId);
        image.setImageUrl("https://cdn.example/ski.jpg");
        image.setAltText("Hero");
        image.setImageType("hero");
        image.setSortOrder(1);
        image.setPrimary(true);
        image.setCreatedAt(product.getCreatedAt());
        image.setUpdatedAt(product.getUpdatedAt());

        ProductTagEntity tag = new ProductTagEntity();
        tag.setId(new ProductTagId(productId, "all-mountain"));

        ProductAdditionalSpecEntity spec = new ProductAdditionalSpecEntity();
        spec.setId(new ProductAdditionalSpecId(productId, "terrain"));
        spec.setSpecValue("all-mountain");

        when(productRepository.findById(productId)).thenReturn(Optional.of(product));
        when(variantRepository.findByProductId(productId)).thenReturn(List.of(variant));
        when(imageRepository.findByProductIdOrderBySortOrderAsc(productId)).thenReturn(List.of(image));
        when(tagRepository.findByIdProductId(productId)).thenReturn(List.of(tag));
        when(specRepository.findByIdProductId(productId)).thenReturn(List.of(spec));
        when(brandRepository.findById(product.getBrandId())).thenReturn(Optional.of(brand));
        when(categoryRepository.findById(product.getCategoryId())).thenReturn(Optional.of(category));

        ProductAggregate aggregate = mapper.requireById(productId);

        assertThat(aggregate.id()).isEqualTo(productId);
        assertThat(aggregate.sku()).isEqualTo("SKU-123");
        assertThat(aggregate.publishStatus()).isEqualTo(PublishStatus.PUBLISHED);
        assertThat(aggregate.brand().name()).isEqualTo("Nordica");
        assertThat(aggregate.category().path()).isEqualTo("/skis");
        assertThat(aggregate.variants()).hasSize(1);
        assertThat(aggregate.variants().getFirst().defaultVariant()).isTrue();
        assertThat(aggregate.images()).hasSize(1);
        assertThat(aggregate.images().getFirst().primary()).isTrue();
        assertThat(aggregate.tags()).containsExactly("all-mountain");
        assertThat(aggregate.additionalSpecs()).containsEntry("terrain", "all-mountain");
        assertThat(aggregate.version()).isEqualTo(3);
    }
}
