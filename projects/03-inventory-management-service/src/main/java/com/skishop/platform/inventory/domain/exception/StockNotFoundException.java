package com.skishop.platform.inventory.domain.exception;

public class StockNotFoundException extends RuntimeException {

    private final String sku;

    public StockNotFoundException(String sku) {
        super("Stock item not found for sku=" + sku);
        this.sku = sku;
    }

    public String getSku() {
        return sku;
    }
}
