package com.skishop.platform.usermanagement.controller;

import com.skishop.platform.usermanagement.application.MissingIdempotencyKeyException;
import com.skishop.platform.usermanagement.application.RoleAssignmentApplicationService;
import com.skishop.platform.usermanagement.application.RoleGrantResult;
import com.skishop.platform.usermanagement.application.RoleOperationResult;
import com.skishop.platform.usermanagement.domain.model.RoleType;
import com.skishop.platform.usermanagement.dto.RoleApprovalRequest;
import com.skishop.platform.usermanagement.dto.RoleGrantRequest;
import com.skishop.platform.usermanagement.dto.RoleRevokeRequest;
import com.skishop.platform.usermanagement.support.UserRoleMapper;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.Locale;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
public class UserRoleController {

    private final RoleAssignmentApplicationService roleAssignmentService;
    private final UserRoleMapper mapper;

    public UserRoleController(RoleAssignmentApplicationService roleAssignmentService, UserRoleMapper mapper) {
        this.roleAssignmentService = roleAssignmentService;
        this.mapper = mapper;
    }

    @PostMapping(path = "/{userId}/roles", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> grantRole(
            @PathVariable("userId") String userId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
            @Valid @RequestBody RoleGrantRequest request) {
        enforceIdempotency(idempotencyKey);

        RoleGrantResult result = roleAssignmentService.grant(
                mapper.toGrantCommand(idempotencyKey, userId, correlationId, traceId, request));

        HttpHeaders headers = new HttpHeaders();
        headers.add("Idempotency-Key", idempotencyKey);
        headers.add("Idempotency-Replayed", Boolean.toString(result.replayed()));
        headers.add("X-Role-Assignment-Id", result.assignmentId());
        headers.add("X-Role-Approval-Required", Boolean.toString(result.approvalRequired()));
        if (result.grantedAt() != null) {
            headers.add("X-Role-Granted-At", result.grantedAt().toString());
        }
        if (result.approvalExpiresAt() != null) {
            headers.add("X-Role-Approval-Expires-At", result.approvalExpiresAt().toString());
        }

        if (result.approvalRequired()) {
            return (result.replayed() ? ResponseEntity.ok() : ResponseEntity.accepted()).headers(headers).build();
        }

        if (result.replayed()) {
            return ResponseEntity.ok().headers(headers).build();
        }

        return ResponseEntity.created(roleUri(userId, request.role())).headers(headers).build();
    }

    @PostMapping(path = "/{userId}/roles/{role}/approve", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> approveRole(
            @PathVariable("userId") String userId,
            @PathVariable("role") RoleType role,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
            @Valid @RequestBody RoleApprovalRequest request) {
        enforceIdempotency(idempotencyKey);

        RoleOperationResult result = roleAssignmentService.approve(
                mapper.toApprovalCommand(userId, role, idempotencyKey, correlationId, traceId, request));

        return (result.replayed() ? ResponseEntity.ok() : ResponseEntity.noContent())
                .header("Idempotency-Key", idempotencyKey)
                .header("X-Role-Assignment-Id", result.assignmentId())
                .header("Idempotency-Replayed", Boolean.toString(result.replayed()))
                .build();
    }

    @DeleteMapping(path = "/{userId}/roles/{role}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> revokeRole(
            @PathVariable("userId") String userId,
            @PathVariable("role") RoleType role,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
            @Valid @RequestBody RoleRevokeRequest request) {
        enforceIdempotency(idempotencyKey);

        RoleOperationResult result = roleAssignmentService.revoke(
                mapper.toRevokeCommand(userId, role, idempotencyKey, correlationId, traceId, request));

        return (result.replayed() ? ResponseEntity.ok() : ResponseEntity.noContent())
                .header("Idempotency-Key", idempotencyKey)
                .header("X-Role-Assignment-Id", result.assignmentId())
                .header("Idempotency-Replayed", Boolean.toString(result.replayed()))
                .build();
    }

    private static void enforceIdempotency(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException();
        }
    }

    private static URI roleUri(String userId, RoleType role) {
        String normalizedRole = role.name().toLowerCase(Locale.ROOT);
        return URI.create("/api/v1/users/" + userId + "/roles/" + normalizedRole);
    }
}
