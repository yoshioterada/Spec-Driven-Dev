package com.skishop.platform.support.application.command;

/**
 * Command to resume snoozed SLA timers for a support case.
 * Resumes SLA countdown after snooze period ends or dependency is resolved.
 */
public record ResumeCaseCommand(
    String caseId
) {
}
