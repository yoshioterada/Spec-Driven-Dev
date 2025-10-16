package com.skishop.platform.inventory.domain.exception;

public class CatalogIngestionException extends RuntimeException {

    public CatalogIngestionException(String message, Throwable cause) {
        super(message, cause);
    }

    public CatalogIngestionException(String message) {
        super(message);
    }
}
