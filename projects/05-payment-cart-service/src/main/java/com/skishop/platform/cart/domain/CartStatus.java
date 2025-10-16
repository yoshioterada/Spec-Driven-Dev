package com.skishop.platform.cart.domain;

/**
 * Cart status lifecycle states.
 */
public enum CartStatus {
    ACTIVE,
    CHECKOUT_PENDING,
    CHECKED_OUT,
    ABANDONED,
    EXPIRED
}
