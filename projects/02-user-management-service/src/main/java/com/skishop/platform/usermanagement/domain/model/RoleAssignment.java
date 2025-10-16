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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "role_assignment")
public class RoleAssignment {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "profile_id")
    private Profile profile;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", length = 32, nullable = false)
    private RoleType role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private RoleAssignmentStatus status;

    @Column(name = "approval_required", nullable = false)
    private boolean approvalRequired;

    @Column(name = "approval_expires_at")
    private OffsetDateTime approvalExpiresAt;

    @Column(name = "requested_by", length = 64)
    private String requestedBy;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "granted_by", length = 64)
    private String grantedBy;

    @Column(name = "granted_at")
    private OffsetDateTime grantedAt;

    @Column(name = "revoked_by", length = 64)
    private String revokedBy;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected RoleAssignment() {
        // JPA
    }

    public RoleAssignment(
            String id,
            Profile profile,
            RoleType role,
            boolean approvalRequired,
            String requestedBy,
            OffsetDateTime requestedAt,
            OffsetDateTime approvalExpiresAt) {
        this.id = Objects.requireNonNull(id);
        this.profile = Objects.requireNonNull(profile);
        this.role = Objects.requireNonNull(role);
        this.approvalRequired = approvalRequired;
        this.status = approvalRequired ? RoleAssignmentStatus.PENDING_APPROVAL : RoleAssignmentStatus.ACTIVE;
        this.requestedBy = requestedBy;
        this.requestedAt = Objects.requireNonNull(requestedAt);
        this.approvalExpiresAt = approvalExpiresAt;
        if (!approvalRequired) {
            this.grantedBy = requestedBy;
            this.grantedAt = requestedAt;
        }
    }

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }

    public String getId() {
        return id;
    }

    public Profile getProfile() {
        return profile;
    }

    public RoleType getRole() {
        return role;
    }

    public RoleAssignmentStatus getStatus() {
        return status;
    }

    public boolean isApprovalRequired() {
        return approvalRequired;
    }

    public OffsetDateTime getApprovalExpiresAt() {
        return approvalExpiresAt;
    }

    public String getRequestedBy() {
        return requestedBy;
    }

    public OffsetDateTime getRequestedAt() {
        return requestedAt;
    }

    public String getGrantedBy() {
        return grantedBy;
    }

    public OffsetDateTime getGrantedAt() {
        return grantedAt;
    }

    public String getRevokedBy() {
        return revokedBy;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public long getVersion() {
        return version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void reinitializeForGrant(
            boolean approvalRequired,
            String requestedBy,
            OffsetDateTime requestedAt,
            OffsetDateTime approvalExpiresAt) {
        this.approvalRequired = approvalRequired;
        this.approvalExpiresAt = approvalExpiresAt;
        this.requestedBy = Objects.requireNonNull(requestedBy);
        this.requestedAt = Objects.requireNonNull(requestedAt);
        this.revokedBy = null;
        this.revokedAt = null;
        if (approvalRequired) {
            this.status = RoleAssignmentStatus.PENDING_APPROVAL;
            this.grantedBy = null;
            this.grantedAt = null;
        } else {
            this.status = RoleAssignmentStatus.ACTIVE;
            this.grantedBy = requestedBy;
            this.grantedAt = requestedAt;
        }
    }

    public void markApproved(String approverId, OffsetDateTime approvedAt) {
        this.status = RoleAssignmentStatus.ACTIVE;
        this.grantedBy = approverId;
        this.grantedAt = Objects.requireNonNull(approvedAt);
    }

    public void markRejected(String approverId, OffsetDateTime decidedAt) {
        this.status = RoleAssignmentStatus.REVOKED;
        this.revokedBy = approverId;
        this.revokedAt = Objects.requireNonNull(decidedAt);
    }

    public void markRevoked(String actorId, OffsetDateTime revokedAt) {
        this.status = RoleAssignmentStatus.REVOKED;
        this.revokedBy = actorId;
        this.revokedAt = Objects.requireNonNull(revokedAt);
    }

    public void expireApproval(OffsetDateTime expiredAt) {
        if (status == RoleAssignmentStatus.PENDING_APPROVAL) {
            this.status = RoleAssignmentStatus.REVOKED;
            this.revokedAt = Objects.requireNonNull(expiredAt);
        }
    }
}
