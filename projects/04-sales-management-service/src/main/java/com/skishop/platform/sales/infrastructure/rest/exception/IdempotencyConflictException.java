package com.skishop.platform.sales.infrastructure.rest.exception;

/**
 * Exception thrown when an idempotency key is reused with a different request payload.
 * Per Spec §4, this should result in HTTP 409 Conflict to prevent semantic replay issues.
 */
public class IdempotencyConflictException extends RuntimeException {
    
    private final String idempotencyKey;
    
    public IdempotencyConflictException(String idempotencyKey) {
        super(String.format("Idempotency key reused with different payload: %s", idempotencyKey));
        this.idempotencyKey = idempotencyKey;
    }
    
    public String getIdempotencyKey() {
        return idempotencyKey;
    }
}
