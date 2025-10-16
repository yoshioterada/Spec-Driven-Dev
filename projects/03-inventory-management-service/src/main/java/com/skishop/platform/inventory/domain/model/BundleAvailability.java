package com.skishop.platform.inventory.domain.model;

import java.util.List;

public record BundleAvailability(
        String bundleSku,
        String displayName,
        boolean active,
        int availableBundles,
        List<ComponentAvailability> components) {

    public record ComponentAvailability(String componentSku, int requiredQuantity, int availableQuantity) {}
}
