package com.skishop.platform.sales.domain.event;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

public record PaymentAuthorizedEvent(
    String eventId,
    String paymentIntentId,
    String orderId,
    String currency,
    BigDecimal authorizedAmount,
    ZonedDateTime expiresAt,
    String correlationId,
    String traceId
) {}
