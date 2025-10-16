package com.skishop.platform.inventory.domain.exception;

public class BundleNotFoundException extends RuntimeException {

    private final String bundleSku;

    public BundleNotFoundException(String bundleSku) {
        super("Bundle not found for SKU " + bundleSku);
        this.bundleSku = bundleSku;
    }

    public String getBundleSku() {
        return bundleSku;
    }
}
