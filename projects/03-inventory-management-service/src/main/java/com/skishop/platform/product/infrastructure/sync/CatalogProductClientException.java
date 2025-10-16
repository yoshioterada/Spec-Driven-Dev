package com.skishop.platform.product.infrastructure.sync;

public class CatalogProductClientException extends RuntimeException {

    public CatalogProductClientException(String message) {
        super(message);
    }

    public CatalogProductClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
