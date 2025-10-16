package com.skishop.platform.product.application.service;

import com.skishop.platform.product.domain.exception.ProductNotFoundException;
import com.skishop.platform.product.domain.model.ProductAggregate;
import com.skishop.platform.product.domain.model.ProductImage;
import com.skishop.platform.product.domain.model.ProductVariant;
import com.skishop.platform.product.domain.model.PublishStatus;
import com.skishop.platform.product.infrastructure.persistence.entity.BrandEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.CategoryEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductAdditionalSpecEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductImageEntity;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductVariantEntity;
import com.skishop.platform.product.infrastructure.persistence.repository.BrandJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.CategoryJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductAdditionalSpecJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductImageJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductTagJpaRepository;
import com.skishop.platform.product.infrastructure.persistence.repository.ProductVariantJpaRepository;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Helper component that assembles the rich {@link ProductAggregate} view from persistence entities.
 */
public class ProductAggregateMapper {

    private final ProductJpaRepository productRepository;
    private final ProductVariantJpaRepository variantRepository;
    private final ProductImageJpaRepository imageRepository;
    private final ProductTagJpaRepository tagRepository;
    private final ProductAdditionalSpecJpaRepository specRepository;
    private final BrandJpaRepository brandRepository;
    private final CategoryJpaRepository categoryRepository;

    public ProductAggregateMapper(
            ProductJpaRepository productRepository,
            ProductVariantJpaRepository variantRepository,
            ProductImageJpaRepository imageRepository,
            ProductTagJpaRepository tagRepository,
            ProductAdditionalSpecJpaRepository specRepository,
            BrandJpaRepository brandRepository,
            CategoryJpaRepository categoryRepository) {
        this.productRepository = productRepository;
        this.variantRepository = variantRepository;
        this.imageRepository = imageRepository;
        this.tagRepository = tagRepository;
        this.specRepository = specRepository;
        this.brandRepository = brandRepository;
        this.categoryRepository = categoryRepository;
    }

    public Optional<ProductAggregate> findById(UUID productId) {
        return productRepository.findById(productId).map(this::toAggregate);
    }

    public ProductAggregate requireById(UUID productId) {
        return findById(productId).orElseThrow(() -> new ProductNotFoundException(productId));
    }

    public ProductAggregate toAggregate(ProductEntity entity) {
        UUID productId = entity.getId();
        BrandEntity brand = brandRepository
                .findById(entity.getBrandId())
                .orElseThrow(() -> new ProductNotFoundException("Brand not found for product %s".formatted(productId)));
        CategoryEntity category = categoryRepository
                .findById(entity.getCategoryId())
                .orElseThrow(() -> new ProductNotFoundException("Category not found for product %s".formatted(productId)));

        List<ProductVariant> variants = variantRepository.findByProductId(productId).stream()
                .sorted(Comparator.comparing(ProductVariantEntity::getVariantType, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ProductVariantEntity::getVariantValue, String.CASE_INSENSITIVE_ORDER))
                .map(ProductAggregateMapper::mapVariant)
                .toList();

        List<ProductImage> images = imageRepository.findByProductIdOrderBySortOrderAsc(productId).stream()
                .map(ProductAggregateMapper::mapImage)
                .toList();

        List<String> tags = tagRepository.findByIdProductId(productId).stream()
                .map(tag -> tag.getId().getTag())
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();

        Map<String, String> specs = specRepository.findByIdProductId(productId).stream()
                .sorted(Comparator.comparing(entitySpec -> entitySpec.getId().getSpecKey().toLowerCase(Locale.ROOT)))
                .collect(Collectors.toMap(
                        spec -> spec.getId().getSpecKey(),
                        ProductAdditionalSpecEntity::getSpecValue,
                        (existing, replacement) -> replacement,
                        LinkedHashMap::new));

        PublishStatus publishStatus = PublishStatus.from(entity.getPublishStatus());
        int version = Optional.ofNullable(entity.getVersion()).orElse(0);
        BigDecimal basePrice = Optional.ofNullable(entity.getBasePrice()).orElse(BigDecimal.ZERO);

        return new ProductAggregate(
                productId,
                entity.getSku(),
                entity.getName(),
                entity.getDescription(),
                entity.getShortDescription(),
                new ProductAggregate.BrandSummary(brand.getId(), brand.getName(), brand.isActive()),
                new ProductAggregate.CategorySummary(
                        category.getId(),
                        category.getName(),
                        category.getPath(),
                        category.isActive(),
                        category.getParentId(),
                        category.getLevel()),
                publishStatus,
                entity.isActive(),
                entity.isFeatured(),
                entity.isDiscontinued(),
                entity.isShadowCopy(),
                entity.getMaterial(),
                entity.getSkiType(),
                entity.getDifficultyLevel(),
                entity.getLength(),
                entity.getWidth(),
                entity.getWeight(),
                entity.getRadius(),
                entity.getFlex(),
                basePrice,
                entity.getSalePrice(),
                entity.getCostPrice(),
                entity.getCatalogVersion(),
                entity.getSalesCount(),
                entity.getViewCount(),
                entity.getPublishedAt(),
                entity.getDiscontinuedAt(),
                entity.getIngestedAt(),
                entity.getLastSyncedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                version,
                variants,
                images,
                tags,
                specs);
    }

    private static ProductVariant mapVariant(ProductVariantEntity entity) {
        return new ProductVariant(
                entity.getId(),
                entity.getProductId(),
                entity.getVariantType(),
                entity.getVariantValue(),
                entity.getSku(),
                entity.getAdditionalPrice(),
                entity.isDefaultVariant(),
                entity.getStockQuantity(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    private static ProductImage mapImage(ProductImageEntity entity) {
        return new ProductImage(
                entity.getId(),
                entity.getProductId(),
                entity.getImageUrl(),
                entity.getAltText(),
                entity.getImageType(),
                entity.getSortOrder(),
                entity.isPrimary(),
                entity.getEtag(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
