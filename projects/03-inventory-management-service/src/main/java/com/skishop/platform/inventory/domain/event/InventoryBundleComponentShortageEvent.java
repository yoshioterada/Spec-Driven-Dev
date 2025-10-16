package com.skishop.platform.inventory.domain.event;

import java.time.OffsetDateTime;
import java.util.List;

public record InventoryBundleComponentShortageEvent(
        String bundleSku,
        int requestedQuantity,
        List<ComponentShortage> shortages,
        OffsetDateTime occurredAt) {

    public record ComponentShortage(String componentSku, int requiredQuantity, int availableQuantity) {}
}
