package com.skishop.platform.product.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductImageRequest(
        UUID id,
        @NotBlank @Size(max = 2048) String imageUrl,
        @Size(max = 512) String altText,
        @Size(max = 64) String imageType,
        Integer sortOrder,
        Boolean primary,
        @Size(max = 128) String etag) {}
