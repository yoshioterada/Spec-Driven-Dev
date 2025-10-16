package com.skishop.platform.sales.infrastructure.idempotency;

import java.time.Instant;

/**
 * Record stored in Redis for idempotency tracking.
 * Stores request hash, status, and response snippet for 30-minute TTL.
 */
public record IdempotencyRecord(
    String idempotencyKey,
    String requestHash,
    String status,
    String responseSnippet,
    Instant createdAt
) {
}
