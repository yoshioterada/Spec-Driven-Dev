package com.skishop.platform.inventory.domain.exception;

public class StockAdjustmentException extends RuntimeException {

    private final String sku;
    private final String warehouseId;

    public StockAdjustmentException(String sku, String warehouseId, String message) {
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
