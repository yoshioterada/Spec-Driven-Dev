package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record ProfilePreferenceUpdatedEvent(
        String profileId,
        String preferenceKey,
        String preferenceValue,
        String classification,
        String source,
        OffsetDateTime updatedAt,
        boolean removed
) { }
