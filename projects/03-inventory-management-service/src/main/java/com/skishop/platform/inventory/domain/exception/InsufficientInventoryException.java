package com.skishop.platform.inventory.domain.exception;

public class InsufficientInventoryException extends RuntimeException {

    private final String sku;
    private final String warehouseId;

    public InsufficientInventoryException(String sku, String warehouseId, String message) {
        super(message);
        this.sku = sku;
        this.warehouseId = warehouseId;
    }

    public String getSku() {
        return sku;
    }

    public String getWarehouseId() {
        return warehouseId;
    }
}
