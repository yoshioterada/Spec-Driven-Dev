package com.skishop.platform.inventory.api.dto;

import com.skishop.platform.inventory.domain.model.AvailabilityView;
import java.time.OffsetDateTime;

public record AvailabilityEntryResponse(
        String sku,
        String warehouseId,
        String channel,
        int availableQuantity,
        int safetyStock,
        boolean discontinued,
        OffsetDateTime snapshotTime) {

    public static AvailabilityEntryResponse fromDomain(AvailabilityView view) {
        return new AvailabilityEntryResponse(
                view.sku(),
                view.warehouseId(),
                view.channel(),
                view.availableQuantity(),
                view.safetyStock(),
                view.discontinued(),
                view.snapshotTime());
    }
}
