package com.skishop.platform.product.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.skishop.platform.product.domain.model.PublishStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductUpsertRequest(
        @NotBlank @Size(max = 64) String sku,
        @NotBlank @Size(max = 255) String name,
        @Size(max = 4000) String description,
        @Size(max = 1024) String shortDescription,
        @NotNull UUID brandId,
        @NotNull UUID categoryId,
        @NotNull PublishStatus publishStatus,
        boolean active,
        boolean featured,
        Boolean discontinued,
        Boolean shadowCopy,
        @Size(max = 128) String material,
        @Size(max = 128) String skiType,
        @Size(max = 128) String difficultyLevel,
        @Size(max = 64) String length,
        @Size(max = 64) String width,
        @Size(max = 64) String weight,
        @Size(max = 64) String radius,
        @Size(max = 64) String flex,
        @NotNull @DecimalMin(value = "0.0", inclusive = true) BigDecimal basePrice,
        @DecimalMin(value = "0.0", inclusive = true) BigDecimal salePrice,
        @DecimalMin(value = "0.0", inclusive = true) BigDecimal costPrice,
        Long catalogVersion,
        OffsetDateTime publishedAt,
        OffsetDateTime discontinuedAt,
        @Valid List<ProductVariantRequest> variants,
        @Valid List<ProductImageRequest> images,
        List<@NotBlank @Size(max = 128) String> tags,
        Map<@NotBlank @Size(max = 128) String, @NotBlank @Size(max = 2048) String> additionalSpecs) {}
