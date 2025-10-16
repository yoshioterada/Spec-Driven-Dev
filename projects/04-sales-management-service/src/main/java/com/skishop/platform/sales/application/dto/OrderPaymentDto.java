package com.skishop.platform.sales.application.dto;

import java.time.ZonedDateTime;

public record OrderPaymentDto(
    String id,
    String paymentIntentId,
    String status,
    MoneyDto amount,
    ZonedDateTime authorizedAt,
    ZonedDateTime capturedAt
) {}
