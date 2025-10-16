package com.skishop.platform.inventory.api.dto;

import com.skishop.platform.inventory.domain.model.BundleAvailability;
import java.util.List;

public record BundleAvailabilityResponse(
        String bundleSku,
        String displayName,
        boolean active,
        int availableBundles,
        List<ComponentAvailabilityResponse> components) {

    public static BundleAvailabilityResponse from(BundleAvailability availability) {
        return new BundleAvailabilityResponse(
                availability.bundleSku(),
                availability.displayName(),
                availability.active(),
                availability.availableBundles(),
                availability.components().stream()
                        .map(component -> new ComponentAvailabilityResponse(
                                component.componentSku(),
                                component.requiredQuantity(),
                                component.availableQuantity()))
                        .toList());
    }

    public record ComponentAvailabilityResponse(String componentSku, int requiredQuantity, int availableQuantity) {}
}
