package com.skishop.platform.usermanagement.dto;

import java.time.OffsetDateTime;

public record UserProfileResponse(
        String userId,
        String firstName,
        String lastName,
        String email,
        String locale,
        boolean marketingOptIn,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long version,
        OffsetDateTime lastAuthenticatedAt,
        boolean fromCache
) { }
