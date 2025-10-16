package com.skishop.platform.product.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductVariantRequest(
        UUID id,
        @NotBlank @Size(max = 128) String variantType,
        @NotBlank @Size(max = 128) String variantValue,
        @NotBlank @Size(max = 64) String sku,
        @DecimalMin(value = "0.0", inclusive = true) BigDecimal additionalPrice,
        Boolean defaultVariant,
        Integer stockQuantity) {}
