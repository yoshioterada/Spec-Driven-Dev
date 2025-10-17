package com.skishop.platform.coupon.dto;

import java.math.BigDecimal;

public record CampaignMetricsDto(
        String campaignId,
        int totalIssued,
        int totalRedeemed,
        int totalRevoked,
        int totalExpired,
        BigDecimal budgetConsumed,
        BigDecimal budgetRemaining,
        String period
) {
}
