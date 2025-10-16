package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record ProfileDeletionRequestedEvent(
        String profileId,
        String requestedBy,
        String reason,
        OffsetDateTime requestedAt
) { }
