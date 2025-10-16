package com.skishop.platform.usermanagement.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Objects;

@Entity
@Table(name = "role_audit")
public class RoleAudit {

    @Id
    @Column(length = 26, nullable = false, updatable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_assignment_id")
    private RoleAssignment roleAssignment;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", length = 64, nullable = false)
    private RoleAuditAction action;

    @Column(name = "actor_id", length = 64, nullable = false)
    private String actorId;

    @Column(name = "actor_role", length = 32)
    private String actorRole;

    @Column(name = "detail", columnDefinition = "text")
    private String detail;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    protected RoleAudit() {
        // JPA
    }

    public RoleAudit(
            String id,
            RoleAssignment roleAssignment,
            RoleAuditAction action,
            String actorId,
            String actorRole,
            String detail,
            OffsetDateTime occurredAt) {
        this.id = Objects.requireNonNull(id);
        this.roleAssignment = Objects.requireNonNull(roleAssignment);
        this.action = Objects.requireNonNull(action);
        this.actorId = Objects.requireNonNull(actorId);
        this.actorRole = actorRole;
        this.detail = detail;
        this.occurredAt = Objects.requireNonNullElseGet(occurredAt, OffsetDateTime::now);
    }

    public String getId() {
        return id;
    }

    public RoleAssignment getRoleAssignment() {
        return roleAssignment;
    }

    public RoleAuditAction getAction() {
        return action;
    }

    public String getActorId() {
        return actorId;
    }

    public String getActorRole() {
        return actorRole;
    }

    public String getDetail() {
        return detail;
    }

    public OffsetDateTime getOccurredAt() {
        return occurredAt;
    }
}
