package com.skishop.platform.product.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.skishop.platform.product.domain.model.PublishStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PatchProductRequest(
        @Size(max = 255) String name,
        @Size(max = 4000) String description,
        @Size(max = 1024) String shortDescription,
        PublishStatus publishStatus,
        Boolean active,
        Boolean featured,
        Boolean discontinued,
        @Size(max = 128) String material,
        @Size(max = 128) String skiType,
        @Size(max = 128) String difficultyLevel,
        @Size(max = 64) String length,
        @Size(max = 64) String width,
        @Size(max = 64) String weight,
        @Size(max = 64) String radius,
        @Size(max = 64) String flex,
        @DecimalMin(value = "0.0", inclusive = true) BigDecimal basePrice,
        @DecimalMin(value = "0.0", inclusive = true) BigDecimal salePrice,
        @DecimalMin(value = "0.0", inclusive = true) BigDecimal costPrice) {}
