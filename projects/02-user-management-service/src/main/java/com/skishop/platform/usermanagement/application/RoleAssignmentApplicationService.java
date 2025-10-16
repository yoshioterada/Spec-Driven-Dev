package com.skishop.platform.usermanagement.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.event.RoleAssignmentGrantedEvent;
import com.skishop.platform.usermanagement.application.event.RoleAssignmentPendingApprovalEvent;
import com.skishop.platform.usermanagement.application.event.RoleAssignmentRevokedEvent;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.RoleApproval;
import com.skishop.platform.usermanagement.domain.model.RoleApprovalStatus;
import com.skishop.platform.usermanagement.domain.model.RoleAssignment;
import com.skishop.platform.usermanagement.domain.model.RoleAssignmentStatus;
import com.skishop.platform.usermanagement.domain.model.RoleAudit;
import com.skishop.platform.usermanagement.domain.model.RoleAuditAction;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleApprovalRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleAssignmentRepository;
import com.skishop.platform.usermanagement.domain.repository.RoleAuditRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class RoleAssignmentApplicationService {

    private static final String DUAL_APPROVAL_FLAG = "FEAT_USER_DUAL_APPROVAL_ROLE_GRANT";

    private final ProfileRepository profileRepository;
    private final RoleAssignmentRepository roleAssignmentRepository;
    private final RoleApprovalRepository roleApprovalRepository;
    private final RoleAuditRepository roleAuditRepository;
    private final OutboxEventRepository outboxEventRepository;
                private final FeatureFlagService featureFlagService;
                private final OutboxEventFactory outboxEventFactory;
                private final RoleIdempotencyService roleIdempotencyService;
                private final MeterRegistry meterRegistry;
                private final Timer roleGrantTimer;
                private final Counter roleGrantSuccessCounter;
                private final Counter roleGrantFailureCounter;
                private final Counter roleApproveFailureCounter;
                private final Counter roleRevokeFailureCounter;

    public RoleAssignmentApplicationService(
            ProfileRepository profileRepository,
            RoleAssignmentRepository roleAssignmentRepository,
            RoleApprovalRepository roleApprovalRepository,
            RoleAuditRepository roleAuditRepository,
            OutboxEventRepository outboxEventRepository,
            FeatureFlagService featureFlagService,
            OutboxEventFactory outboxEventFactory,
                        RoleIdempotencyService roleIdempotencyService,
                        MeterRegistry meterRegistry) {
        this.profileRepository = profileRepository;
        this.roleAssignmentRepository = roleAssignmentRepository;
        this.roleApprovalRepository = roleApprovalRepository;
        this.roleAuditRepository = roleAuditRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.featureFlagService = featureFlagService;
        this.outboxEventFactory = outboxEventFactory;
        this.roleIdempotencyService = roleIdempotencyService;
                this.meterRegistry = meterRegistry;
                this.roleGrantTimer = meterRegistry.timer("user.role.grant.latency");
                this.roleGrantSuccessCounter = meterRegistry.counter("user.role.grant.success_total");
                this.roleGrantFailureCounter = meterRegistry.counter("user.role.grant.failure_rate");
                this.roleApproveFailureCounter = meterRegistry.counter("user.role.approve.failure_rate");
                this.roleRevokeFailureCounter = meterRegistry.counter("user.role.revoke.failure_rate");
    }

    @Transactional
    public RoleGrantResult grant(RoleGrantCommand command) {
        Objects.requireNonNull(command);
                Timer.Sample sample = Timer.start(meterRegistry);
        Profile profile = profileRepository
                .findById(command.profileId())
                .orElseThrow(() -> new ProfileNotFoundException(command.profileId()));

        String keyHash = IdempotencyHasher.sha256(command.idempotencyKey().trim());
        String requestHash = IdempotencyHasher.sha256ForRoleGrant(command);

                try {
                        RoleGrantResult result = roleIdempotencyService
                                        .findGrant(keyHash, requestHash, command.profileId(), command.role())
                                        .orElseGet(() -> executeGrant(command, profile, keyHash, requestHash));
                        roleGrantSuccessCounter.increment();
                        sample.stop(roleGrantTimer);
                        return result;
                } catch (RuntimeException ex) {
                        roleGrantFailureCounter.increment();
                        sample.stop(roleGrantTimer);
                        throw ex;
                }
    }

    private RoleGrantResult executeGrant(
            RoleGrantCommand command, Profile profile, String keyHash, String requestHash) {
        boolean dualApprovalRequired = isDualApprovalRequired(command);
        OffsetDateTime requestedAt = command.requestedAt();

        RoleAssignment assignment = roleAssignmentRepository
                .findByProfileIdAndRole(profile.getId(), command.role())
                .map(existing -> handleExistingAssignmentForGrant(existing, dualApprovalRequired, command))
                .orElseGet(() -> createNewAssignment(profile, command, dualApprovalRequired));

        assignment = roleAssignmentRepository.save(assignment);

        RoleGrantResult result;

        if (dualApprovalRequired) {
            RoleApproval approval = new RoleApproval(
                    UlidCreator.getMonotonicUlid().toString(), assignment, command.requestedBy(), requestedAt, command.approvalExpiresAt());
            roleApprovalRepository.save(approval);

            RoleAudit audit = new RoleAudit(
                    UlidCreator.getMonotonicUlid().toString(),
                    assignment,
                    RoleAuditAction.ROLE_REQUESTED,
                    command.requestedBy(),
                    command.requestedByRole(),
                    command.comment(),
                    requestedAt);
            roleAuditRepository.save(audit);

            RoleAssignmentPendingApprovalEvent eventPayload = new RoleAssignmentPendingApprovalEvent(
                    assignment.getId(),
                    profile.getId(),
                    command.role().name(),
                    command.requestedBy(),
                    command.requestedByRole(),
                    requestedAt,
                    command.approvalExpiresAt(),
                    approval.getId());
            outboxEventRepository.save(outboxEventFactory.createRoleEvent(
                    assignment.getId(),
                    "User.RoleAssignment.PendingApproval",
                    eventPayload,
                    requestedAt,
                    command.correlationId(),
                    command.traceId()));

            result = new RoleGrantResult(
                    assignment.getId(), assignment.getStatus(), true, null, command.approvalExpiresAt(), false);
        } else {
            RoleAudit audit = new RoleAudit(
                    UlidCreator.getMonotonicUlid().toString(),
                    assignment,
                    RoleAuditAction.ROLE_GRANTED,
                    command.requestedBy(),
                    command.requestedByRole(),
                    command.comment(),
                    assignment.getGrantedAt());
            roleAuditRepository.save(audit);

            RoleAssignmentGrantedEvent eventPayload = new RoleAssignmentGrantedEvent(
                    assignment.getId(),
                    profile.getId(),
                    command.role().name(),
                    assignment.getGrantedBy(),
                    assignment.getGrantedAt(),
                    assignment.getVersion());
            outboxEventRepository.save(outboxEventFactory.createRoleEvent(
                    assignment.getId(),
                    "User.RoleAssignment.Granted",
                    eventPayload,
                    assignment.getGrantedAt(),
                    command.correlationId(),
                    command.traceId()));

            result = new RoleGrantResult(
                    assignment.getId(), assignment.getStatus(), false, assignment.getGrantedAt(), null, false);
        }

        RoleGrantResult finalResult = result;
        runAfterCommit(() -> roleIdempotencyService.storeGrant(keyHash, requestHash, finalResult));
        return result;
    }

        @Transactional
        public RoleOperationResult approve(RoleApprovalCommand command) {
                Objects.requireNonNull(command);

                String keyHash = IdempotencyHasher.sha256(command.idempotencyKey().trim());
                String requestHash = IdempotencyHasher.sha256ForRoleApproval(command);

                try {
                        return roleIdempotencyService
                                        .findApproval(keyHash, requestHash, command.profileId(), command.role())
                                        .orElseGet(() -> executeApproval(command, keyHash, requestHash));
                } catch (RuntimeException ex) {
                        roleApproveFailureCounter.increment();
                        throw ex;
                }
        }

        private RoleOperationResult executeApproval(
                    RoleApprovalCommand command, String keyHash, String requestHash) {
                RoleAssignment assignment = roleAssignmentRepository
                        .findByProfileIdAndRole(command.profileId(), command.role())
                        .orElseThrow(() -> new RoleAssignmentNotFoundException(command.profileId(), command.role()));

                if (!assignment.isApprovalRequired()) {
                    throw new RoleAssignmentConflictException(
                            command.profileId(),
                            command.role(),
                            "approval-not-required",
                            "Role does not require approval under current policy");
                }

                if (assignment.getStatus() == RoleAssignmentStatus.REVOKED) {
                    throw new RoleAssignmentConflictException(
                            command.profileId(),
                            command.role(),
                            "role-revoked",
                            "Role assignment has been revoked and cannot be approved");
                }

                if (assignment.getStatus() == RoleAssignmentStatus.ACTIVE) {
                    RoleOperationResult alreadyApproved = new RoleOperationResult(assignment.getId(), true);
                    runAfterCommit(() -> roleIdempotencyService.storeApproval(keyHash, requestHash, alreadyApproved));
                    return alreadyApproved;
                }

                RoleApproval approval = roleApprovalRepository
                        .findFirstByRoleAssignmentIdAndStatusInOrderByRequestedAtDesc(
                                assignment.getId(), List.of(RoleApprovalStatus.PENDING))
                        .orElseThrow(() -> new RoleApprovalNotFoundException(command.profileId(), command.role()));

                if (approval.getExpiresAt() != null && command.approvedAt().isAfter(approval.getExpiresAt())) {
                    throw new RoleAssignmentConflictException(
                            command.profileId(),
                            command.role(),
                            "approval-expired",
                            "Approval window expired for role grant");
                }

                assignment.markApproved(command.approverId(), command.approvedAt());
                approval.approve(command.approverId(), command.approverRole(), command.approvedAt());

                assignment = roleAssignmentRepository.save(assignment);
                roleApprovalRepository.save(approval);

                OffsetDateTime occurredAt = assignment.getGrantedAt();

                RoleAudit approvalAudit = new RoleAudit(
                        UlidCreator.getMonotonicUlid().toString(),
                        assignment,
                        RoleAuditAction.ROLE_APPROVED,
                        command.approverId(),
                        command.approverRole(),
                        command.approvalId(),
                        occurredAt);
                roleAuditRepository.save(approvalAudit);

                RoleAudit grantedAudit = new RoleAudit(
                        UlidCreator.getMonotonicUlid().toString(),
                        assignment,
                        RoleAuditAction.ROLE_GRANTED,
                        command.approverId(),
                        command.approverRole(),
                        null,
                        occurredAt);
                roleAuditRepository.save(grantedAudit);

                RoleAssignmentGrantedEvent eventPayload = new RoleAssignmentGrantedEvent(
                        assignment.getId(),
                        assignment.getProfile().getId(),
                        assignment.getRole().name(),
                        assignment.getGrantedBy(),
                        occurredAt,
                        assignment.getVersion());
                outboxEventRepository.save(outboxEventFactory.createRoleEvent(
                        assignment.getId(),
                        "User.RoleAssignment.Granted",
                        eventPayload,
                        occurredAt,
                        command.correlationId(),
                        command.traceId()));

                RoleOperationResult result = new RoleOperationResult(assignment.getId(), false);
                runAfterCommit(() -> roleIdempotencyService.storeApproval(keyHash, requestHash, result));
                return result;
            }

    @Transactional
    public RoleOperationResult revoke(RoleRevokeCommand command) {
        Objects.requireNonNull(command);

        String keyHash = IdempotencyHasher.sha256(command.idempotencyKey().trim());
        String requestHash = IdempotencyHasher.sha256ForRoleRevoke(command);

                try {
                        return roleIdempotencyService
                                        .findRevoke(keyHash, requestHash, command.profileId(), command.role())
                                        .orElseGet(() -> executeRevoke(command, keyHash, requestHash));
                } catch (RuntimeException ex) {
                        roleRevokeFailureCounter.increment();
                        throw ex;
                }
    }

    private RoleOperationResult executeRevoke(
            RoleRevokeCommand command, String keyHash, String requestHash) {
        RoleAssignment assignment = roleAssignmentRepository
                .findByProfileIdAndRole(command.profileId(), command.role())
                .orElseThrow(() -> new RoleAssignmentNotFoundException(command.profileId(), command.role()));

        if (assignment.getStatus() == RoleAssignmentStatus.REVOKED) {
            RoleOperationResult alreadyRevoked = new RoleOperationResult(assignment.getId(), true);
            runAfterCommit(() -> roleIdempotencyService.storeRevoke(keyHash, requestHash, alreadyRevoked));
            return alreadyRevoked;
        }

        assignment.markRevoked(command.actorId(), command.revokedAt());
        assignment = roleAssignmentRepository.save(assignment);

        roleApprovalRepository
                .findFirstByRoleAssignmentIdAndStatusInOrderByRequestedAtDesc(
                        assignment.getId(), List.of(RoleApprovalStatus.PENDING))
                .ifPresent(pendingApproval -> {
                    pendingApproval.reject(command.actorId(), command.actorRole(), command.revokedAt(), command.reason());
                    roleApprovalRepository.save(pendingApproval);
                });

        RoleAudit audit = new RoleAudit(
                UlidCreator.getMonotonicUlid().toString(),
                assignment,
                RoleAuditAction.ROLE_REVOKED,
                command.actorId(),
                command.actorRole(),
                command.reason(),
                command.revokedAt());
        roleAuditRepository.save(audit);

        RoleAssignmentRevokedEvent eventPayload = new RoleAssignmentRevokedEvent(
                assignment.getId(),
                assignment.getProfile().getId(),
                assignment.getRole().name(),
                assignment.getRevokedBy(),
                assignment.getRevokedAt(),
                command.reason(),
                assignment.getVersion());
        outboxEventRepository.save(outboxEventFactory.createRoleEvent(
                assignment.getId(),
                "User.RoleAssignment.Revoked",
                eventPayload,
                assignment.getRevokedAt(),
                command.correlationId(),
                command.traceId()));

        RoleOperationResult result = new RoleOperationResult(assignment.getId(), false);
        runAfterCommit(() -> roleIdempotencyService.storeRevoke(keyHash, requestHash, result));
        return result;
    }

    private RoleAssignment handleExistingAssignmentForGrant(
            RoleAssignment existing, boolean dualApprovalRequired, RoleGrantCommand command) {
        if (existing.getStatus() == RoleAssignmentStatus.ACTIVE) {
            throw new RoleAssignmentConflictException(
                    command.profileId(),
                    command.role(),
                    "already-active",
                    "Role is already active for the profile");
        }

        if (existing.getStatus() == RoleAssignmentStatus.PENDING_APPROVAL) {
            throw new RoleAssignmentConflictException(
                    command.profileId(),
                    command.role(),
                    "pending-approval",
                    "Role assignment is pending approval");
        }

        existing.reinitializeForGrant(dualApprovalRequired, command.requestedBy(), command.requestedAt(), command.approvalExpiresAt());
        return existing;
    }

    private RoleAssignment createNewAssignment(Profile profile, RoleGrantCommand command, boolean dualApprovalRequired) {
        return new RoleAssignment(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                command.role(),
                dualApprovalRequired,
                command.requestedBy(),
                command.requestedAt(),
                command.approvalExpiresAt());
    }

        private void runAfterCommit(Runnable action) {
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                                @Override
                                public void afterCommit() {
                                        action.run();
                                }
                        });
                } else {
                        action.run();
                }
        }

                private boolean isDualApprovalRequired(RoleGrantCommand command) {
                if (command.forceApproval()) {
                        return true;
                }
                return featureFlagService.isEnabled(DUAL_APPROVAL_FLAG) && command.role().requiresDualApproval();
    }
}
