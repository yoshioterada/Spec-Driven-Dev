package com.skishop.platform.inventory.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public record BundleUpsertRequest(
        @NotBlank String bundleSku,
        @NotBlank String displayName,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean active,
        @Size(min = 1) List<@Valid ComponentRequest> components) {

    public record ComponentRequest(@NotBlank String componentSku, @Positive int quantity) {}

    public boolean isActive() {
        return active == null || Boolean.TRUE.equals(active);
    }
}
