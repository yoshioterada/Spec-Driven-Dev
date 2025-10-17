package com.skishop.platform.support.domain.valueobject;

/**
 * Current status of an SLA timer.
 */
public enum TimerStatus {
    /**
     * Timer is active and counting down.
     */
    ACTIVE,

    /**
     * Timer has been temporarily paused/snoozed.
     */
    SNOOZED,

    /**
     * Timer deadline has been met successfully.
     */
    MET,

    /**
     * Timer deadline was not met (SLA breach).
     */
    BREACHED,

    /**
     * Timer has been cancelled (e.g., case closed).
     */
    CANCELLED
}
