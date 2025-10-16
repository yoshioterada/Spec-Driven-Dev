package com.skishop.platform.usermanagement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

public record RoleRevokeRequest(
        @NotBlank @Size(max = 64) String actorId,
        @Size(max = 64) String actorRole,
        @Size(max = 512) String reason,
        OffsetDateTime revokedAt) {}
