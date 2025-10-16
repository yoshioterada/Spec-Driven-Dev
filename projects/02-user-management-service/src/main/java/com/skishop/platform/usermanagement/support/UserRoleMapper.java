package com.skishop.platform.usermanagement.support;

import com.skishop.platform.usermanagement.application.RoleApprovalCommand;
import com.skishop.platform.usermanagement.application.RoleGrantCommand;
import com.skishop.platform.usermanagement.application.RoleRevokeCommand;
import com.skishop.platform.usermanagement.domain.model.RoleType;
import com.skishop.platform.usermanagement.dto.RoleApprovalRequest;
import com.skishop.platform.usermanagement.dto.RoleGrantRequest;
import com.skishop.platform.usermanagement.dto.RoleRevokeRequest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
public class UserRoleMapper {

    private final Clock clock;

    public UserRoleMapper(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public RoleGrantCommand toGrantCommand(
            String idempotencyKey,
            String profileId,
            String correlationId,
            String traceId,
            RoleGrantRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        OffsetDateTime requestedAt = OffsetDateTime.now(clock);
        return new RoleGrantCommand(
                idempotencyKey,
                profileId,
                request.role(),
                request.requestedBy(),
                request.requestedByRole(),
                requestedAt,
                request.approvalExpiresAt(),
        request.comment(),
        Boolean.TRUE.equals(request.forceApproval()),
                correlationId,
                traceId);
    }

    public RoleApprovalCommand toApprovalCommand(
            String profileId,
            RoleType role,
            String idempotencyKey,
            String correlationId,
            String traceId,
            RoleApprovalRequest request) {
        Objects.requireNonNull(request, "request must not be null");
    boolean approvedAtProvided = request.approvedAt() != null;
    OffsetDateTime approvedAt = approvedAtProvided ? request.approvedAt() : OffsetDateTime.now(clock);
        return new RoleApprovalCommand(
                idempotencyKey,
                profileId,
                role,
                request.approverId(),
                request.approverRole(),
                request.approvalId(),
        approvedAt,
        approvedAtProvided,
                correlationId,
                traceId);
    }

    public RoleRevokeCommand toRevokeCommand(
            String profileId,
            RoleType role,
            String idempotencyKey,
            String correlationId,
            String traceId,
            RoleRevokeRequest request) {
        Objects.requireNonNull(request, "request must not be null");
    boolean revokedAtProvided = request.revokedAt() != null;
    OffsetDateTime revokedAt = revokedAtProvided ? request.revokedAt() : OffsetDateTime.now(clock);
        return new RoleRevokeCommand(
                idempotencyKey,
                profileId,
                role,
                request.actorId(),
                request.actorRole(),
                request.reason(),
        revokedAt,
        revokedAtProvided,
                correlationId,
                traceId);
    }
}
