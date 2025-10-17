package com.skishop.platform.support.domain.entity;

import com.github.f4b6a3.ulid.Ulid;
import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.support.domain.valueobject.CaseStatus;
import com.skishop.platform.support.domain.valueobject.Severity;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Support Case aggregate root representing a customer or staff support request.
 * Manages case lifecycle, notes, attachments, and SLA timers.
 */
@Entity
@Table(name = "support_case", indexes = {
    @Index(name = "idx_support_case_status_severity", columnList = "status, severity"),
    @Index(name = "idx_support_case_response_due", columnList = "response_due_at"),
    @Index(name = "idx_support_case_resolution_due", columnList = "resolution_due_at"),
    @Index(name = "idx_support_case_user_hash", columnList = "user_hash")
})
@EntityListeners(AuditingEntityListener.class)
public class SupportCase {

    @Id
    @Column(name = "case_id", nullable = false, length = 26)
    private String caseId;

    @Column(name = "user_hash", nullable = false, length = 64)
    private String userHash;

    @Column(name = "category", nullable = false, length = 100)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private Severity severity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CaseStatus status;

    @Column(name = "summary", nullable = false, length = 500)
    private String summary;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "opened_at", nullable = false)
    @CreatedDate
    private Instant openedAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "response_due_at")
    private Instant responseDueAt;

    @Column(name = "resolution_due_at")
    private Instant resolutionDueAt;

    @Column(name = "current_assignee_hash", length = 64)
    private String currentAssigneeHash;

    @Column(name = "escalation_level", nullable = false)
    private Integer escalationLevel = 0;

    @Column(name = "order_id", length = 26)
    private String orderId;

    @Column(name = "shipment_id", length = 26)
    private String shipmentId;

    @Column(name = "rma_id", length = 26)
    private String rmaId;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @Column(name = "updated_at")
    @LastModifiedDate
    private Instant updatedAt;

    @OneToMany(mappedBy = "supportCase", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CaseNote> notes = new ArrayList<>();

    @OneToMany(mappedBy = "supportCase", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CaseAttachment> attachments = new ArrayList<>();

    @OneToMany(mappedBy = "supportCase", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<CaseSLATimer> slaTimers = new ArrayList<>();

    protected SupportCase() {
        // JPA constructor
    }

    public SupportCase(String userHash, String category, Severity severity, String summary, String description) {
        this.caseId = UlidCreator.getMonotonicUlid().toString();
        this.userHash = Objects.requireNonNull(userHash, "userHash cannot be null");
        this.category = Objects.requireNonNull(category, "category cannot be null");
        this.severity = Objects.requireNonNull(severity, "severity cannot be null");
        this.summary = Objects.requireNonNull(summary, "summary cannot be null");
        this.description = description;
        this.status = CaseStatus.OPEN;
        this.escalationLevel = 0;
    }

    public void addNote(CaseNote note) {
        notes.add(note);
        note.setSupportCase(this);
    }

    public void addAttachment(CaseAttachment attachment) {
        attachments.add(attachment);
        attachment.setSupportCase(this);
    }

    public void addSLATimer(CaseSLATimer timer) {
        slaTimers.add(timer);
        timer.setSupportCase(this);
    }

    public void assignTo(String assigneeHash) {
        this.currentAssigneeHash = assigneeHash;
        if (this.status == CaseStatus.OPEN) {
            this.status = CaseStatus.IN_PROGRESS;
        }
    }

    public void escalate() {
        this.escalationLevel++;
        this.status = CaseStatus.ESCALATED;
    }

    public void resolve() {
        this.status = CaseStatus.RESOLVED;
    }

    public void close() {
        this.status = CaseStatus.CLOSED;
        this.closedAt = Instant.now();
    }

    public void updateSeverity(Severity newSeverity) {
        this.severity = Objects.requireNonNull(newSeverity, "severity cannot be null");
    }

    public void updateCategory(String newCategory) {
        this.category = Objects.requireNonNull(newCategory, "category cannot be null");
    }

    // Getters
    public String getCaseId() {
        return caseId;
    }

    public String getUserHash() {
        return userHash;
    }

    public String getCategory() {
        return category;
    }

    public Severity getSeverity() {
        return severity;
    }

    public CaseStatus getStatus() {
        return status;
    }

    public String getSummary() {
        return summary;
    }

    public String getDescription() {
        return description;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public Instant getResponseDueAt() {
        return responseDueAt;
    }

    public void setResponseDueAt(Instant responseDueAt) {
        this.responseDueAt = responseDueAt;
    }

    public Instant getResolutionDueAt() {
        return resolutionDueAt;
    }

    public void setResolutionDueAt(Instant resolutionDueAt) {
        this.resolutionDueAt = resolutionDueAt;
    }

    public String getCurrentAssigneeHash() {
        return currentAssigneeHash;
    }

    public Integer getEscalationLevel() {
        return escalationLevel;
    }

    public String getOrderId() {
        return orderId;
    }

    public void setOrderId(String orderId) {
        this.orderId = orderId;
    }

    public String getShipmentId() {
        return shipmentId;
    }

    public void setShipmentId(String shipmentId) {
        this.shipmentId = shipmentId;
    }

    public String getRmaId() {
        return rmaId;
    }

    public void setRmaId(String rmaId) {
        this.rmaId = rmaId;
    }

    public Long getVersion() {
        return version;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<CaseNote> getNotes() {
        return notes;
    }

    public List<CaseAttachment> getAttachments() {
        return attachments;
    }

    public List<CaseSLATimer> getSlaTimers() {
        return slaTimers;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SupportCase that = (SupportCase) o;
        return Objects.equals(caseId, that.caseId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(caseId);
    }
}
