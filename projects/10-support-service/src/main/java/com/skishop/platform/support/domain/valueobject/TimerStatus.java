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
     * Timer breach is imminent (warning issued).
     */
    WARNED,

    /**
     * Timer deadline has been met successfully.
     */
    MET,

    /**
     * Timer deadline was not met (SLA breach).
     */
    BREACHED,

    /**
     * Timer completed successfully (case closed before breach).
     */
    COMPLETED,

    /**
     * Timer has been cancelled (e.g., case closed).
     */
    CANCELLED
}
