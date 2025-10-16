package com.skishop.platform.product.domain.exception;

import java.util.UUID;

public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(UUID productId) {
        super("Product not found: " + productId);
    }

    public ProductNotFoundException(String message) {
        super(message);
    }
}
