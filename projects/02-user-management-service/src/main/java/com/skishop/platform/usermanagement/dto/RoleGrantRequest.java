package com.skishop.platform.usermanagement.dto;

import com.skishop.platform.usermanagement.domain.model.RoleType;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

public record RoleGrantRequest(
        @NotNull RoleType role,
        @NotBlank @Size(max = 64) String requestedBy,
        @Size(max = 64) String requestedByRole,
        @Size(max = 512) String comment,
        @Future OffsetDateTime approvalExpiresAt,
        Boolean forceApproval) {}
