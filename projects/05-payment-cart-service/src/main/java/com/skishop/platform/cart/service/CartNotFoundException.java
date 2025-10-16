package com.skishop.platform.cart.service;

/**
 * Exception thrown when a cart is not found.
 */
public class CartNotFoundException extends RuntimeException {
    public CartNotFoundException(String message) {
        super(message);
    }
}
