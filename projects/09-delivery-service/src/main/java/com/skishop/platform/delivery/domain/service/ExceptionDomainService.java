package com.skishop.platform.delivery.domain.service;

import com.skishop.platform.delivery.domain.entity.ShipmentException;
import com.skishop.platform.delivery.domain.enums.CompensationType;
import com.skishop.platform.delivery.domain.enums.ExceptionSeverity;
import com.skishop.platform.delivery.domain.enums.ExceptionType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Domain service for exception classification and compensation logic.
 */
@Service
@Slf4j
public class ExceptionDomainService {

    /**
     * Classify exception severity based on exception type.
     *
     * @param exceptionType The type of exception
     * @return The calculated severity level
     */
    public ExceptionSeverity classifyException(ExceptionType exceptionType) {
        return switch (exceptionType) {
            case LOST, DAMAGED -> ExceptionSeverity.CRITICAL;
            case DELIVERY_FAILED, CARRIER_ERROR -> ExceptionSeverity.HIGH;
            case DELAYED, CUSTOMS_HOLD, WEATHER_DELAY -> ExceptionSeverity.MEDIUM;
            case ADDRESS_ISSUE -> ExceptionSeverity.LOW;
        };
    }

    /**
     * Recommend compensation type and amount based on exception type and severity.
     *
     * @param exceptionType The type of exception
     * @param severity The severity level
     * @param orderValue The original order value
     * @return Compensation recommendation
     */
    public CompensationRecommendation recommendCompensation(
            ExceptionType exceptionType,
            ExceptionSeverity severity,
            BigDecimal orderValue) {
        
        CompensationType compensationType;
        BigDecimal compensationAmount;

        switch (exceptionType) {
            case LOST, DAMAGED -> {
                compensationType = CompensationType.FULL_REFUND;
                compensationAmount = orderValue;
            }
            case DELIVERY_FAILED -> {
                compensationType = CompensationType.RESHIPMENT;
                compensationAmount = BigDecimal.ZERO;
            }
            case DELAYED -> {
                compensationType = CompensationType.COUPON;
                // 20% coupon for delays
                compensationAmount = orderValue.multiply(BigDecimal.valueOf(0.20));
            }
            case WEATHER_DELAY, CUSTOMS_HOLD -> {
                compensationType = CompensationType.COUPON;
                // 10% coupon for unavoidable delays
                compensationAmount = orderValue.multiply(BigDecimal.valueOf(0.10));
            }
            case ADDRESS_ISSUE -> {
                compensationType = CompensationType.NONE;
                compensationAmount = BigDecimal.ZERO;
            }
            case CARRIER_ERROR -> {
                compensationType = CompensationType.PARTIAL_REFUND;
                // 50% refund for carrier errors
                compensationAmount = orderValue.multiply(BigDecimal.valueOf(0.50));
            }
            default -> {
                compensationType = CompensationType.NONE;
                compensationAmount = BigDecimal.ZERO;
            }
        }

        log.info("Compensation recommendation for {} ({}): {} of {}",
                exceptionType, severity, compensationType, compensationAmount);

        return new CompensationRecommendation(compensationType, compensationAmount);
    }

    /**
     * Determine if exception requires support escalation.
     *
     * @param severity The exception severity
     * @return true if escalation is required
     */
    public boolean requiresSupportEscalation(ExceptionSeverity severity) {
        return severity == ExceptionSeverity.CRITICAL || severity == ExceptionSeverity.HIGH;
    }

    /**
     * Compensation recommendation value object.
     */
    public record CompensationRecommendation(
            CompensationType type,
            BigDecimal amount
    ) {}
}
