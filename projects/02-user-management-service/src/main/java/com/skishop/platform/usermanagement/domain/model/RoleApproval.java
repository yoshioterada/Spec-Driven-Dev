package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "role_approval")
public class RoleApproval {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_assignment_id")
    private RoleAssignment roleAssignment;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private RoleApprovalStatus status;

    @Column(name = "requested_by", length = 64, nullable = false)
    private String requestedBy;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "approver_id", length = 64)
    private String approverId;

    @Column(name = "approver_role", length = 32)
    private String approverRole;

    @Column(name = "decision_at")
    private OffsetDateTime decisionAt;

    @Column(name = "decision_reason", length = 512)
    private String decisionReason;

    @Column(name = "expires_at")
    private OffsetDateTime expiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected RoleApproval() {
        // JPA
    }

    public RoleApproval(
            String id,
            RoleAssignment roleAssignment,
            String requestedBy,
            OffsetDateTime requestedAt,
            OffsetDateTime expiresAt) {
        this.id = Objects.requireNonNull(id);
        this.roleAssignment = Objects.requireNonNull(roleAssignment);
        this.status = RoleApprovalStatus.PENDING;
        this.requestedBy = Objects.requireNonNull(requestedBy);
        this.requestedAt = Objects.requireNonNull(requestedAt);
        this.expiresAt = expiresAt;
    }

    @PrePersist
    void onCreate() {
        createdAt = OffsetDateTime.now();
    }

    public String getId() {
        return id;
    }

    public RoleAssignment getRoleAssignment() {
        return roleAssignment;
    }

    public RoleApprovalStatus getStatus() {
        return status;
    }

    public String getRequestedBy() {
        return requestedBy;
    }

    public OffsetDateTime getRequestedAt() {
        return requestedAt;
    }

    public String getApproverId() {
        return approverId;
    }

    public String getApproverRole() {
        return approverRole;
    }

    public OffsetDateTime getDecisionAt() {
        return decisionAt;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public long getVersion() {
        return version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void approve(String approverId, String approverRole, OffsetDateTime approvedAt) {
        this.status = RoleApprovalStatus.APPROVED;
        this.approverId = Objects.requireNonNull(approverId);
        this.approverRole = approverRole;
        this.decisionAt = Objects.requireNonNull(approvedAt);
        this.decisionReason = null;
    }

    public void reject(String approverId, String approverRole, OffsetDateTime rejectedAt, String reason) {
        this.status = RoleApprovalStatus.REJECTED;
        this.approverId = Objects.requireNonNull(approverId);
        this.approverRole = approverRole;
        this.decisionAt = Objects.requireNonNull(rejectedAt);
        this.decisionReason = reason;
    }

    public void expire(OffsetDateTime expiredAt) {
        this.status = RoleApprovalStatus.EXPIRED;
        this.decisionAt = Objects.requireNonNull(expiredAt);
    }
}
