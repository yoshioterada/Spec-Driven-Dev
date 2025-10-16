package com.skishop.platform.product.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record ReplaceAdditionalSpecsRequest(
        @NotNull Map<@NotBlank @Size(max = 128) String, @NotBlank @Size(max = 2048) String> specs) {}
