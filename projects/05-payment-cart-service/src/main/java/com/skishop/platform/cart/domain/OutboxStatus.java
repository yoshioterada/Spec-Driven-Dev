package com.skishop.platform.cart.domain;

/**
 * Outbox event status.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
