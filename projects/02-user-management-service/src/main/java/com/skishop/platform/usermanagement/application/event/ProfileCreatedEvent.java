package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record ProfileCreatedEvent(
        String userId,
        String locale,
        boolean marketingOptIn,
        OffsetDateTime createdAt,
        long version) {}
