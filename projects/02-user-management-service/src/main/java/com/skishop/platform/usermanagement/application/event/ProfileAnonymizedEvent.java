package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record ProfileAnonymizedEvent(
        String profileHash,
        OffsetDateTime anonymizedAt,
        String batchId
) { }
