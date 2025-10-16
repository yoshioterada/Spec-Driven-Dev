package com.skishop.platform.inventory.application;

import java.util.Optional;

public record AvailabilityQuery(Optional<String> sku, Optional<String> warehouseId, Optional<String> channel) {

    public AvailabilityQuery {
        sku = sku.map(String::trim).filter(value -> !value.isEmpty());
        warehouseId = warehouseId.map(String::trim).filter(value -> !value.isEmpty());
        channel = channel.map(String::trim).filter(value -> !value.isEmpty());
    }
}
