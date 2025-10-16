package com.skishop.platform.inventory.domain.exception;

public class BundleInactiveException extends RuntimeException {

    private final String bundleSku;

    public BundleInactiveException(String bundleSku) {
        super("Bundle " + bundleSku + " is inactive");
        this.bundleSku = bundleSku;
    }

    public String getBundleSku() {
        return bundleSku;
    }
}
