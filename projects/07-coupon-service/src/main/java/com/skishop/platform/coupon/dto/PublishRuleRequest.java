package com.skishop.platform.coupon.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;

public record PublishRuleRequest(
        @NotBlank String ruleDsl,
        @NotNull OffsetDateTime effectiveFrom,
        OffsetDateTime effectiveTo
) {
}
