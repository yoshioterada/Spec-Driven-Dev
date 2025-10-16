package com.skishop.platform.usermanagement.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import com.skishop.platform.usermanagement.domain.model.RoleType;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class IdempotencyHasherTest {

    @Test
    void sha256ForRoleGrant_ignoresServerGeneratedRequestedAt() {
        RoleGrantCommand original = new RoleGrantCommand(
                "idem-1",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.STAFF,
                "requester",
                "system",
                OffsetDateTime.parse("2025-10-02T03:00:00Z"),
                null,
                "Initial grant",
                false,
                null,
                null);

        RoleGrantCommand retry = new RoleGrantCommand(
                "idem-1",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.STAFF,
                "requester",
                "system",
                OffsetDateTime.parse("2025-10-02T03:05:00Z"),
                null,
                "Initial grant",
                false,
                null,
                null);

        String originalHash = IdempotencyHasher.sha256ForRoleGrant(original);
        String retryHash = IdempotencyHasher.sha256ForRoleGrant(retry);

        assertThat(originalHash).isEqualTo(retryHash);
    }

    @Test
    void sha256ForRoleApproval_includesApprovedAtWhenProvided() {
        RoleApprovalCommand original = new RoleApprovalCommand(
                "idem-approve",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.ADMIN,
                "approver",
                "security",
                "ticket-1",
                OffsetDateTime.parse("2025-10-02T03:10:00Z"),
                true,
                null,
                null);

        RoleApprovalCommand changedTimestamp = new RoleApprovalCommand(
                "idem-approve",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.ADMIN,
                "approver",
                "security",
                "ticket-1",
                OffsetDateTime.parse("2025-10-02T03:15:00Z"),
                true,
                null,
                null);

        String originalHash = IdempotencyHasher.sha256ForRoleApproval(original);
        String changedHash = IdempotencyHasher.sha256ForRoleApproval(changedTimestamp);

        assertThat(originalHash).isNotEqualTo(changedHash);
    }

    @Test
    void sha256ForRoleApproval_ignoresServerGeneratedTimestampWhenNotProvided() {
        RoleApprovalCommand first = new RoleApprovalCommand(
                "idem-approve",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.ADMIN,
                "approver",
                "security",
                "ticket-1",
                OffsetDateTime.parse("2025-10-02T03:10:00Z"),
                false,
                null,
                null);

        RoleApprovalCommand replay = new RoleApprovalCommand(
                "idem-approve",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.ADMIN,
                "approver",
                "security",
                "ticket-1",
                OffsetDateTime.parse("2025-10-02T03:15:00Z"),
                false,
                null,
                null);

        assertThat(IdempotencyHasher.sha256ForRoleApproval(first))
                .isEqualTo(IdempotencyHasher.sha256ForRoleApproval(replay));
    }

    @Test
    void sha256ForRoleRevoke_ignoresServerGeneratedRevokedAt() {
        RoleRevokeCommand first = new RoleRevokeCommand(
                "idem-revoke",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.STAFF,
                "actor",
                "system",
                "cleanup",
                OffsetDateTime.parse("2025-10-02T03:20:00Z"),
                false,
                null,
                null);

        RoleRevokeCommand replay = new RoleRevokeCommand(
                "idem-revoke",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.STAFF,
                "actor",
                "system",
                "cleanup",
                OffsetDateTime.parse("2025-10-02T03:25:00Z"),
                false,
                null,
                null);

        assertThat(IdempotencyHasher.sha256ForRoleRevoke(first))
                .isEqualTo(IdempotencyHasher.sha256ForRoleRevoke(replay));
    }

    @Test
    void sha256ForPreferenceDelete_isStableForReplay() {
        String first = IdempotencyHasher.sha256ForPreferenceDelete(
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                ProfilePreferenceKey.MARKETING_EMAIL,
                "actor",
                "profile-api");
        String replay = IdempotencyHasher.sha256ForPreferenceDelete(
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                ProfilePreferenceKey.MARKETING_EMAIL,
                "actor",
                "profile-api");

        assertThat(first).isEqualTo(replay);
    }

    @Test
    void sha256ForRoleGrant_differsWhenForceApprovalChanges() {
        RoleGrantCommand standard = new RoleGrantCommand(
                "idem-force",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.ADMIN,
                "ops",
                "support",
                OffsetDateTime.parse("2025-10-02T03:00:00Z"),
                null,
                "Grant admin",
                false,
                null,
                null);

        RoleGrantCommand forced = new RoleGrantCommand(
                "idem-force",
                "01K6HDVQ6SCKA6B5VHBX182SGM",
                RoleType.ADMIN,
                "ops",
                "support",
                OffsetDateTime.parse("2025-10-02T03:00:00Z"),
                null,
                "Grant admin",
                true,
                null,
                null);

        assertThat(IdempotencyHasher.sha256ForRoleGrant(standard))
                .isNotEqualTo(IdempotencyHasher.sha256ForRoleGrant(forced));
    }
}
