package com.skishop.platform.usermanagement.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.domain.model.RoleAssignmentStatus;
import com.skishop.platform.usermanagement.domain.model.RoleType;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
class RoleIdempotencyService {

    private static final String GRANT_PREFIX = "usermgmt:idempotency:role:grant:";
    private static final String APPROVE_PREFIX = "usermgmt:idempotency:role:approve:";
    private static final String REVOKE_PREFIX = "usermgmt:idempotency:role:revoke:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    RoleIdempotencyService(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            @Value("${idempotency.role.ttl:PT30M}") Duration ttl) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.ttl = ttl;
    }

    Optional<RoleGrantResult> findGrant(String keyHash, String requestHash, String profileId, RoleType role) {
        return getGrantEntry(keyHash)
                .map(entry -> {
                    validateRequestHash(entry.requestHash(), requestHash, profileId, role);
                    return new RoleGrantResult(
                            entry.payload().assignmentId(),
                            RoleAssignmentStatus.valueOf(entry.payload().status()),
                            entry.payload().approvalRequired(),
                            entry.payload().grantedAt(),
                            entry.payload().approvalExpiresAt(),
                            true);
                });
    }

    void storeGrant(String keyHash, String requestHash, RoleGrantResult result) {
        GrantPayload payload = new GrantPayload(
                result.assignmentId(),
                result.status().name(),
                result.approvalRequired(),
                result.grantedAt(),
                result.approvalExpiresAt());
        writeValue(GRANT_PREFIX + keyHash, new CachedGrant(requestHash, payload));
    }

    Optional<RoleOperationResult> findApproval(String keyHash, String requestHash, String profileId, RoleType role) {
        return getOperationEntry(APPROVE_PREFIX, keyHash)
                .map(entry -> {
                    validateRequestHash(entry.requestHash(), requestHash, profileId, role);
                    return new RoleOperationResult(entry.assignmentId(), true);
                });
    }

    void storeApproval(String keyHash, String requestHash, RoleOperationResult result) {
        writeValue(APPROVE_PREFIX + keyHash, new CachedOperation(requestHash, result.assignmentId()));
    }

    Optional<RoleOperationResult> findRevoke(String keyHash, String requestHash, String profileId, RoleType role) {
        return getOperationEntry(REVOKE_PREFIX, keyHash)
                .map(entry -> {
                    validateRequestHash(entry.requestHash(), requestHash, profileId, role);
                    return new RoleOperationResult(entry.assignmentId(), true);
                });
    }

    void storeRevoke(String keyHash, String requestHash, RoleOperationResult result) {
        writeValue(REVOKE_PREFIX + keyHash, new CachedOperation(requestHash, result.assignmentId()));
    }

    private Optional<CachedGrant> getGrantEntry(String keyHash) {
        return readValue(GRANT_PREFIX + keyHash, CachedGrant.class);
    }

    private Optional<CachedOperation> getOperationEntry(String prefix, String keyHash) {
        return readValue(prefix + keyHash, CachedOperation.class);
    }

    private <T> Optional<T> readValue(String key, Class<T> type) {
        String value = redisTemplate.opsForValue().get(key);
        if (!StringUtils.hasText(value)) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(value, type));
        } catch (JsonProcessingException ex) {
            redisTemplate.delete(key);
            throw new IllegalStateException("Unable to deserialize idempotency cache entry", ex);
        }
    }

    private void writeValue(String key, Object value) {
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize idempotency cache entry", ex);
        }
    }

    private static void validateRequestHash(
            String existingHash, String expectedHash, String profileId, RoleType role) {
        if (!existingHash.equals(expectedHash)) {
            throw new RoleAssignmentConflictException(
                    profileId,
                    role,
                    "idempotency-mismatch",
                    "Idempotency-Key has already been used with different request payload");
        }
    }

    private record CachedGrant(String requestHash, GrantPayload payload) {}

    private record GrantPayload(
            String assignmentId,
            String status,
            boolean approvalRequired,
            OffsetDateTime grantedAt,
            OffsetDateTime approvalExpiresAt) {}

    private record CachedOperation(String requestHash, String assignmentId) {}
}
