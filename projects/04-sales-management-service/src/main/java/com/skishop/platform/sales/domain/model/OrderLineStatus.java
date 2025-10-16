package com.skishop.platform.sales.domain.model;

public enum OrderLineStatus {
    PENDING,
    RESERVED,
    RESERVATION_FAILED,
    ALLOCATED,
    SHIPPED,
    DELIVERED,
    RETURN_REQUESTED,
    RETURNED,
    CANCELED
}
