package com.skishop.platform.authentication.dto;

import java.time.Instant;

public record SessionSummary(
        String sessionId,
        String deviceHash,
        Instant issuedAt,
        Instant expiresAt) {
}
