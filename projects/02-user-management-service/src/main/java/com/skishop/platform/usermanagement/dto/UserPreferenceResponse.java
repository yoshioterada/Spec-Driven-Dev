package com.skishop.platform.usermanagement.dto;

import java.time.OffsetDateTime;

public record UserPreferenceResponse(
        String preferenceKey,
        String value,
        String classification,
        String source,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) { }
