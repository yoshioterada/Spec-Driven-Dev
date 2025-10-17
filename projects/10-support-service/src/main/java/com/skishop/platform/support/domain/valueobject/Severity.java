package com.skishop.platform.support.domain.valueobject;

/**
 * Severity level of a support case, determining priority and SLA timers.
 */
public enum Severity {
    /**
     * Critical - immediate attention required (e.g., payment failures, security issues).
     */
    CRITICAL,

    /**
     * High - significant customer impact (e.g., delivery exceptions, defective products).
     */
    HIGH,

    /**
     * Medium - moderate impact (e.g., general inquiries, minor issues).
     */
    MEDIUM,

    /**
     * Low - minimal impact (e.g., feature requests, suggestions).
     */
    LOW
}
