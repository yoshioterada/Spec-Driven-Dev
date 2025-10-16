package com.skishop.platform.usermanagement.application.event;

import java.time.OffsetDateTime;

public record ProfileContactBounceRecordedEvent(
        String profileId,
        String contactId,
        String channelType,
        String contactHash,
        String bounceReason,
        OffsetDateTime bounceAt,
        boolean verificationRequired,
        OffsetDateTime verificationDueAt) {}
