package com.skishop.platform.coupon.dto;

import java.time.OffsetDateTime;

public record RuleVersionDto(
        String id,
        String ruleId,
        int version,
        OffsetDateTime effectiveFrom,
        OffsetDateTime effectiveTo,
        String checksum,
        OffsetDateTime createdAt
) {
}
