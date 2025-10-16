package com.skishop.platform.usermanagement.domain.model;

public enum OutboxEventStatus {
    PENDING,
    IN_PROGRESS,
    SENT,
    FAILED
}
