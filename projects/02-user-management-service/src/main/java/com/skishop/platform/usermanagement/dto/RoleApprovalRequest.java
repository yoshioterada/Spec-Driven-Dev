package com.skishop.platform.usermanagement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

public record RoleApprovalRequest(
        @NotBlank @Size(max = 64) String approverId,
        @Size(max = 64) String approverRole,
        @Size(max = 64) String approvalId,
        OffsetDateTime approvedAt) {}
