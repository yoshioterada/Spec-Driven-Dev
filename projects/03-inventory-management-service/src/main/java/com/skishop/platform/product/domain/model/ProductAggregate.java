package com.skishop.platform.product.domain.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain representation of a product aggregate enriched with brand, category, and child entities.
 */
public record ProductAggregate(
        UUID id,
        String sku,
        String name,
        String description,
        String shortDescription,
        BrandSummary brand,
        CategorySummary category,
        PublishStatus publishStatus,
        boolean active,
        boolean featured,
        boolean discontinued,
        boolean shadowCopy,
        String material,
        String skiType,
        String difficultyLevel,
        String length,
        String width,
        String weight,
        String radius,
        String flex,
        BigDecimal basePrice,
        BigDecimal salePrice,
        BigDecimal costPrice,
        Long catalogVersion,
        Long salesCount,
        Long viewCount,
        OffsetDateTime publishedAt,
        OffsetDateTime discontinuedAt,
        OffsetDateTime ingestedAt,
        OffsetDateTime lastSyncedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        int version,
        List<ProductVariant> variants,
        List<ProductImage> images,
        List<String> tags,
        Map<String, String> additionalSpecs) {

    public ProductAggregate {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(sku, "sku");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(brand, "brand");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(publishStatus, "publishStatus");
        Objects.requireNonNull(basePrice, "basePrice");
        Objects.requireNonNull(variants, "variants");
        Objects.requireNonNull(images, "images");
        Objects.requireNonNull(tags, "tags");
        Objects.requireNonNull(additionalSpecs, "additionalSpecs");
        variants = List.copyOf(variants);
        images = List.copyOf(images);
        tags = List.copyOf(tags);
        additionalSpecs = Map.copyOf(additionalSpecs);
    }

    public boolean isPublished() {
        return publishStatus == PublishStatus.PUBLISHED;
    }

    public boolean isDiscontinued() {
        return publishStatus == PublishStatus.DISCONTINUED || discontinued;
    }

    public String eTag() {
        return "\"" + version + ":" + basePrice.hashCode() + ":" + sku.hashCode() + "\"";
    }

    public record BrandSummary(UUID id, String name, boolean active) {
        public BrandSummary {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
        }
    }

    public record CategorySummary(UUID id, String name, String path, boolean active, UUID parentId, Integer level) {
        public CategorySummary {
            Objects.requireNonNull(id, "id");
        }
    }
}
