package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Locale;

final class IdempotencyHasher {

    private static final HexFormat HEX = HexFormat.of();

    private IdempotencyHasher() {}

    static String sha256(String value) {
        return digest(value);
    }

    static String sha256ForProfilePayload(String firstName, String lastName, String email, Locale locale, boolean marketingOptIn) {
        String payload = String.join(
                "|",
                firstName.trim(),
                lastName.trim(),
                email.trim().toLowerCase(Locale.ROOT),
                locale.toLanguageTag(),
                Boolean.toString(marketingOptIn));
        return digest(payload);
    }

    static String sha256ForRoleGrant(RoleGrantCommand command) {
        String payload = String.join(
                "|",
                command.profileId().trim(),
                command.role().name(),
                command.requestedBy().trim(),
                normalizeString(command.requestedByRole()),
                normalizeDate(command.approvalExpiresAt()),
                normalizeString(command.comment()),
                Boolean.toString(command.forceApproval()));
        return digest(payload);
    }

    static String sha256ForRoleApproval(RoleApprovalCommand command) {
        String payload = String.join(
                "|",
                command.profileId().trim(),
                command.role().name(),
                command.approverId().trim(),
                normalizeString(command.approverRole()),
                normalizeString(command.approvalId()),
        command.approvedAtProvided() ? command.approvedAt().toString() : "");
        return digest(payload);
    }

    static String sha256ForRoleRevoke(RoleRevokeCommand command) {
        String payload = String.join(
                "|",
                command.profileId().trim(),
                command.role().name(),
                command.actorId().trim(),
                normalizeString(command.actorRole()),
                normalizeString(command.reason()),
        command.revokedAtProvided() ? command.revokedAt().toString() : "");
        return digest(payload);
    }

    static String sha256ForPreferenceDelete(
        String profileId, ProfilePreferenceKey key, String actorId, String source) {
    String payload = String.join(
        "|",
        profileId.trim(),
        key.name(),
        actorId.trim(),
        normalizeString(source));
    return digest(payload);
    }

    private static String normalizeString(String value) {
        return value == null ? "" : value.trim();
    }

    private static String normalizeDate(OffsetDateTime value) {
        return value == null ? "" : value.toString();
    }

    private static String digest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
