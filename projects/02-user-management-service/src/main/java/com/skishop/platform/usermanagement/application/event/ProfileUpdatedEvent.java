package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;
import java.util.List;

public record ProfileUpdatedEvent(
        String userId,
        OffsetDateTime updatedAt,
        long version,
        List<String> changedFields,
        String locale,
        Boolean marketingOptIn) {}
