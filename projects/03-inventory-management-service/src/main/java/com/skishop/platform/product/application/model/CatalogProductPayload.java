package com.skishop.platform.product.application.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CatalogProductPayload(
        UUID productId,
        String sku,
        String name,
        String description,
        String shortDescription,
        CatalogBrand brand,
        CatalogCategory category,
        boolean active,
        boolean featured,
        boolean discontinued,
        boolean shadowCopy,
        String publishStatus,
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
        Long salesCount,
        Long viewCount,
        OffsetDateTime publishedAt,
        OffsetDateTime discontinuedAt,
        Long catalogVersion,
        OffsetDateTime ingestedAt,
        OffsetDateTime lastSyncedAt,
        String checksum,
        List<CatalogVariant> variants,
        List<CatalogImage> images,
        List<String> tags,
        Map<String, String> additionalSpecs) {

    public record CatalogBrand(
            UUID id,
            String name,
            String description,
            String country,
            String logoUrl,
            String websiteUrl,
            boolean featured,
            boolean active,
            OffsetDateTime ingestedAt,
            OffsetDateTime lastSyncedAt,
            Long catalogVersion,
            String checksum) {}

    public record CatalogCategory(
            UUID id,
            String name,
            String description,
            UUID parentId,
            String path,
            Integer level,
            Integer sortOrder,
            boolean active,
            String imageUrl,
            OffsetDateTime ingestedAt,
            OffsetDateTime lastSyncedAt,
            Long catalogVersion,
            String checksum) {}

    public record CatalogVariant(
            UUID id,
            String variantType,
            String variantValue,
            String sku,
            BigDecimal additionalPrice,
            boolean defaultVariant,
            Integer stockQuantity,
            OffsetDateTime ingestedAt,
            OffsetDateTime lastSyncedAt,
            String checksum) {}

    public record CatalogImage(
            UUID id,
            String imageUrl,
            String altText,
            String imageType,
            Integer sortOrder,
            boolean primary,
            String etag,
            OffsetDateTime ingestedAt,
            OffsetDateTime lastSyncedAt,
            String checksum) {}
}
