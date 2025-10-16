package com.skishop.platform.product.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductResponse(
        UUID id,
        String sku,
        String name,
        String description,
        String shortDescription,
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
        BrandResponse brand,
        CategoryResponse category,
        List<VariantResponse> variants,
        List<ImageResponse> images,
        List<String> tags,
        Map<String, String> additionalSpecs,
        String etag) {

    public record BrandResponse(UUID id, String name, boolean active) {}

    public record CategoryResponse(UUID id, String name, String path, boolean active, UUID parentId, Integer level) {}

    public record VariantResponse(
            UUID id,
            String variantType,
            String variantValue,
            String sku,
            BigDecimal additionalPrice,
            boolean defaultVariant,
            Integer stockQuantity,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {}

    public record ImageResponse(
            UUID id,
            String imageUrl,
            String altText,
            String imageType,
            Integer sortOrder,
            boolean primary,
            String etag,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {}
}
