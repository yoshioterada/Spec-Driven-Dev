package com.skishop.platform.usermanagement.application;

public record RequestProfileDeletionCommand(
        String requestedBy,
        String reason,
        String correlationId,
        String traceId) {
    public RequestProfileDeletionCommand {
        if (requestedBy == null || requestedBy.isBlank()) {
            throw new IllegalArgumentException("requestedBy must be provided");
        }
    }
}
