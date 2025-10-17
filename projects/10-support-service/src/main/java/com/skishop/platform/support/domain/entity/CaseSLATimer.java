package com.skishop.platform.support.domain.entity;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.support.domain.valueobject.SLAType;
import com.skishop.platform.support.domain.valueobject.TimerStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;

/**
 * Case SLA Timer entity representing response or resolution deadlines.
 * Tracks SLA compliance and breach warnings.
 */
@Entity
@Table(name = "support_case_sla_timer", indexes = {
    @Index(name = "idx_sla_timer_due_status", columnList = "due_at, status"),
    @Index(name = "idx_sla_timer_case", columnList = "case_id")
})
public class CaseSLATimer {

    @Id
    @Column(name = "timer_id", nullable = false, length = 26)
    private String timerId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "case_id", nullable = false)
    private SupportCase supportCase;

    @Enumerated(EnumType.STRING)
    @Column(name = "sla_type", nullable = false, length = 20)
    private SLAType slaType;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TimerStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected CaseSLATimer() {
        // JPA constructor
    }

    public CaseSLATimer(String caseId, SLAType slaType, Instant dueAt) {
        this.timerId = UlidCreator.getMonotonicUlid().toString();
        this.slaType = Objects.requireNonNull(slaType, "slaType cannot be null");
        this.dueAt = Objects.requireNonNull(dueAt, "dueAt cannot be null");
        this.status = TimerStatus.ACTIVE;
        this.createdAt = Instant.now();
        // Note: supportCase relationship will be set when persisted
    }

    public String getCaseId() {
        return supportCase != null ? supportCase.getCaseId() : null;
    }

    public void snooze(Instant newDueAt) {
        this.status = TimerStatus.SNOOZED;
        this.dueAt = newDueAt;
        this.updatedAt = Instant.now();
    }

    public void resume() {
        this.status = TimerStatus.ACTIVE;
        this.updatedAt = Instant.now();
    }

    public void markMet() {
        this.status = TimerStatus.MET;
        this.updatedAt = Instant.now();
    }

    public void markWarned() {
        this.status = TimerStatus.WARNED;
        this.updatedAt = Instant.now();
    }

    public void markBreached() {
        this.status = TimerStatus.BREACHED;
        this.updatedAt = Instant.now();
    }

    public void markCompleted() {
        this.status = TimerStatus.COMPLETED;
        this.updatedAt = Instant.now();
    }

    public void cancel() {
        this.status = TimerStatus.CANCELLED;
        this.updatedAt = Instant.now();
    }

    // Getters and Setters
    public String getTimerId() {
        return timerId;
    }

    public SupportCase getSupportCase() {
        return supportCase;
    }

    public void setSupportCase(SupportCase supportCase) {
        this.supportCase = supportCase;
    }

    public SLAType getSlaType() {
        return slaType;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public void setDueAt(Instant dueAt) {
        this.dueAt = dueAt;
    }

    public TimerStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CaseSLATimer that = (CaseSLATimer) o;
        return Objects.equals(timerId, that.timerId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(timerId);
    }
}
