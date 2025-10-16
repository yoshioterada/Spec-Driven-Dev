package com.skishop.platform.product.application.model;

import com.skishop.platform.product.domain.model.PublishStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ProductDraft(
        String sku,
        String name,
        String description,
        String shortDescription,
        UUID brandId,
        UUID categoryId,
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
        OffsetDateTime publishedAt,
        OffsetDateTime discontinuedAt,
        List<VariantDraft> variants,
        List<ImageDraft> images,
        List<String> tags,
        Map<String, String> additionalSpecs) {

    public ProductDraft {
                variants = variants == null ? List.of() : List.copyOf(variants);
                images = images == null ? List.of() : List.copyOf(images);
                tags = tags == null ? List.of() : List.copyOf(tags);
                additionalSpecs = additionalSpecs == null ? Map.of() : Map.copyOf(additionalSpecs);
    }

    public record VariantDraft(
            UUID id,
            String variantType,
            String variantValue,
            String sku,
            BigDecimal additionalPrice,
            boolean defaultVariant,
            Integer stockQuantity) {}

    public record ImageDraft(
            UUID id,
            String imageUrl,
            String altText,
            String imageType,
            Integer sortOrder,
            boolean primary,
            String etag) {}
}
