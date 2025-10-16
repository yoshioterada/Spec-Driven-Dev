package com.skishop.platform.authentication.messaging;

import com.azure.messaging.servicebus.ServiceBusReceivedMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.authentication.application.OutboxService;
import com.skishop.platform.authentication.config.IdentityEventsProperties;
import com.skishop.platform.authentication.config.MfaProperties;
import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.model.InboundEventLog;
import com.skishop.platform.authentication.domain.model.MfaAuditEvent;
import com.skishop.platform.authentication.domain.model.MfaMethod;
import com.skishop.platform.authentication.domain.model.MfaMethodType;
import com.skishop.platform.authentication.domain.model.MfaStatus;
import com.skishop.platform.authentication.domain.repository.InboundEventLogRepository;
import com.skishop.platform.authentication.domain.repository.MfaMethodRepository;
import com.skishop.platform.authentication.domain.repository.SessionRepository;
import com.skishop.platform.authentication.support.RedisTokenSafetyService;
import com.skishop.platform.authentication.support.TokenHash;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.apache.commons.codec.digest.DigestUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdentityUserEventService {

    private static final Logger log = LoggerFactory.getLogger(IdentityUserEventService.class);
    private static final String CONSUMER_NAME = "authentication-service.identity-user-events";
    private static final String ADMIN_OVERRIDE_REASON = "ADMIN_OVERRIDE";
    private static final String EVENT_IDENTITY_USER_CREATED = "Identity.User.Created";
    private static final String EVENT_ALIAS_USER_PROFILE_CREATED = "User.Profile.Created";
    private static final String EVENT_IDENTITY_USER_DISABLED = "Identity.User.Disabled";
    private static final String EVENT_IDENTITY_USER_ANONYMIZED = "Identity.User.Anonymized";

    private final ObjectMapper objectMapper;
    private final InboundEventLogRepository inboundEventLogRepository;
    private final SessionRepository sessionRepository;
    private final MfaMethodRepository mfaMethodRepository;
    private final OutboxService outboxService;
    private final RedisTokenSafetyService tokenSafetyService;
    private final TokenHash tokenHash;
    private final Clock clock;
    private final MfaProperties mfaProperties;
    private final IdentityEventsProperties identityEventsProperties;

    public IdentityUserEventService(ObjectMapper objectMapper,
            InboundEventLogRepository inboundEventLogRepository,
            SessionRepository sessionRepository,
            MfaMethodRepository mfaMethodRepository,
            OutboxService outboxService,
            RedisTokenSafetyService tokenSafetyService,
            TokenHash tokenHash,
            Clock clock,
            MfaProperties mfaProperties,
            IdentityEventsProperties identityEventsProperties) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.inboundEventLogRepository = Objects.requireNonNull(inboundEventLogRepository,
                "inboundEventLogRepository must not be null");
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository must not be null");
        this.mfaMethodRepository = Objects.requireNonNull(mfaMethodRepository,
                "mfaMethodRepository must not be null");
        this.outboxService = Objects.requireNonNull(outboxService, "outboxService must not be null");
        this.tokenSafetyService = Objects.requireNonNull(tokenSafetyService, "tokenSafetyService must not be null");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.mfaProperties = Objects.requireNonNull(mfaProperties, "mfaProperties must not be null");
        this.identityEventsProperties = Objects.requireNonNull(identityEventsProperties,
                "identityEventsProperties must not be null");
    }

    @Transactional
    public void process(ServiceBusReceivedMessage message) {
        Objects.requireNonNull(message, "message must not be null");
        byte[] payload = message.getBody().toBytes();
        JsonNode root = readPayload(payload);
        IdentityEventEnvelope envelope = IdentityEventEnvelope.from(root);
    if (!isRecognizedEvent(envelope.type())) {
        log.debug("Skipping unsupported identity event type={} messageId={} subscription={}",
            envelope.type(), message.getMessageId(), identityEventsProperties.getSubscriptionName());
            return;
        }

        if (inboundEventLogRepository.existsById(envelope.id())) {
            log.debug("Event already processed eventId={} type={}", envelope.id(), envelope.type());
            return;
        }

        switch (normalizeType(envelope.type())) {
            case EVENT_IDENTITY_USER_CREATED -> handleUserCreated(envelope);
            case EVENT_IDENTITY_USER_DISABLED -> handleUserDisabled(envelope);
            case EVENT_IDENTITY_USER_ANONYMIZED -> handleUserAnonymized(envelope);
            default -> log.debug("No handler for identity event type={}", envelope.type());
        }

        InboundEventLog processed = new InboundEventLog();
        processed.setEventId(envelope.id());
        processed.setEventType(envelope.type());
        processed.setConsumerName(CONSUMER_NAME);
        processed.setProcessedAt(clock.instant());
        processed.setPayloadHash(DigestUtils.sha256Hex(payload));
        inboundEventLogRepository.save(processed);
    }

    private void handleUserCreated(IdentityEventEnvelope envelope) {
        JsonNode data = envelope.data();
        String userId = requireText(data, "userId");
        List<String> roles = readRoles(data);
        Instant occurredAt = readTimestamp(data, "createdAt", envelope.occurredAt());

        Optional<MfaMethod> existing = mfaMethodRepository.findByUserIdAndTypeAndStatusNot(
                userId, MfaMethodType.TOTP, MfaStatus.DISABLED);
        if (existing.isPresent()) {
            log.debug("Skipping MFA stub creation because method already exists for userHash={}"
                    + " existingStatus={}",
                    hashIdentifier(userId), existing.get().getStatus());
            return;
        }

        MfaMethod method = new MfaMethod();
        method.setUserId(userId);
        method.setType(MfaMethodType.TOTP);
        method.setStatus(MfaStatus.PENDING);
        method.setIssuer(mfaProperties.issuer());
        method.setAccountName(userId);
        method.setSecretVersion(0);
        method.setSecretCiphertext(null);
        method.setSecretIv(null);
        method.setPendingChallengeCiphertext(null);
        method.setPendingChallengeIv(null);
        method.setPendingChallengeExpiresAt(null);

        MfaAuditEvent auditEvent = new MfaAuditEvent();
        auditEvent.setUserId(userId);
        auditEvent.setAction("USER_CREATED");
        auditEvent.setActor("IDENTITY_SERVICE");
        auditEvent.setOccurredAt(occurredAt != null ? occurredAt : clock.instant());
        Map<String, Object> details = new HashMap<>();
        if (!roles.isEmpty()) {
            details.put("roles", roles);
        }
        if (envelope.correlationId() != null) {
            details.put("correlationId", envelope.correlationId());
        }
        if (!details.isEmpty()) {
            auditEvent.setDetails(details);
        }
        method.addAuditEvent(auditEvent);

        mfaMethodRepository.save(method);
        log.info("Created pending MFA stub for new user userHash={} eventId={}",
                hashIdentifier(userId), envelope.id());
    }

    private void handleUserDisabled(IdentityEventEnvelope envelope) {
        JsonNode data = envelope.data();
        String userId = requireText(data, "userId");
        Instant disabledAt = readTimestamp(data, "disabledAt", envelope.occurredAt());
        Instant effectiveTime = disabledAt != null ? disabledAt : clock.instant();

        List<AuthSession> activeSessions = sessionRepository.findByUserIdAndRevokedFalseOrderByIssuedAtDesc(userId);
        for (AuthSession session : activeSessions) {
            revokeSession(session, effectiveTime);
        }

        if (!activeSessions.isEmpty()) {
            log.info("Disabled user sessions revoked count={} userHash={}",
                    activeSessions.size(), hashIdentifier(userId));
        }

        List<MfaMethod> methods = mfaMethodRepository.findByUserIdAndStatusNot(userId, MfaStatus.DISABLED);
        for (MfaMethod method : methods) {
            method.disable(effectiveTime);
        }
        if (!methods.isEmpty()) {
            mfaMethodRepository.saveAll(methods);
            log.info("Disabled user MFA methods count={} userHash={}"
                    + " eventId={}", methods.size(), hashIdentifier(userId), envelope.id());
        }
    }

    private void handleUserAnonymized(IdentityEventEnvelope envelope) {
        JsonNode data = envelope.data();
        String userId = requireText(data, "userId");
        Instant anonymizedAt = readTimestamp(data, "anonymizedAt", envelope.occurredAt());
        Instant effectiveTime = anonymizedAt != null ? anonymizedAt : clock.instant();

        List<AuthSession> sessions = sessionRepository.findByUserId(userId);
        for (AuthSession session : sessions) {
            if (!session.isRevoked()) {
                revokeSession(session, effectiveTime);
            }
        }
        if (!sessions.isEmpty()) {
            sessionRepository.deleteAllInBatch(sessions);
        }

        List<MfaMethod> methods = mfaMethodRepository.findByUserId(userId);
        if (!methods.isEmpty()) {
            mfaMethodRepository.deleteAllInBatch(methods);
        }

        log.info("Anonymized user artifacts purged sessions={} mfaMethods={} userHash={} eventId={}",
                sessions.size(), methods.size(), hashIdentifier(userId), envelope.id());
    }

    private void revokeSession(AuthSession session, Instant timestamp) {
        if (session.isRevoked()) {
            return;
        }
        session.revoke(ADMIN_OVERRIDE_REASON, timestamp);
        session.getRefreshTokens().forEach(refreshToken -> {
            if (!refreshToken.isUsed()) {
                refreshToken.markUsed(timestamp);
            }
            tokenSafetyService.blacklistRefreshToken(refreshToken.getJwtId());
        });
        AuthSession persisted = sessionRepository.save(session);
        outboxService.enqueueSessionRevoked(persisted, ADMIN_OVERRIDE_REASON);
    }

    private boolean isRecognizedEvent(String eventType) {
        if (eventType == null) {
            return false;
        }
        String normalized = normalizeType(eventType);
        return EVENT_IDENTITY_USER_CREATED.equals(normalized)
                || EVENT_IDENTITY_USER_DISABLED.equals(normalized)
                || EVENT_IDENTITY_USER_ANONYMIZED.equals(normalized);
    }

    private String normalizeType(String eventType) {
        if (EVENT_ALIAS_USER_PROFILE_CREATED.equals(eventType)) {
            return EVENT_IDENTITY_USER_CREATED;
        }
        return eventType;
    }

    private JsonNode readPayload(byte[] payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to deserialize identity event payload", ex);
        }
    }

    private List<String> readRoles(JsonNode data) {
        List<String> roles = new ArrayList<>();
        JsonNode rolesNode = data.get("roles");
        if (rolesNode != null && rolesNode.isArray()) {
            rolesNode.forEach(node -> {
                if (node.isTextual()) {
                    roles.add(node.asText());
                }
            });
        }
        return roles;
    }

    private String requireText(JsonNode data, String fieldName) {
        JsonNode node = data.get(fieldName);
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            throw new IllegalStateException("Event payload missing required field " + fieldName);
        }
        return node.asText();
    }

    private Instant readTimestamp(JsonNode data, String fieldName, Instant defaultValue) {
        JsonNode node = data.get(fieldName);
        if (node == null || node.isNull() || node.asText().isBlank()) {
            return defaultValue;
        }
        try {
            return Instant.parse(node.asText());
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to parse timestamp field " + fieldName, ex);
        }
    }

    private String hashIdentifier(String raw) {
        try {
            return tokenHash.hash(raw);
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    private record IdentityEventEnvelope(String id,
                                         String type,
                                         Instant occurredAt,
                                         String producer,
                                         String schemaVersion,
                                         String correlationId,
                                         String traceId,
                                         JsonNode data) {

        private static IdentityEventEnvelope from(JsonNode root) {
            String id = textValue(root, "id");
            String type = textValue(root, "type");
            Instant occurredAt = parseInstant(root.get("occurred_at"));
            String producer = textValue(root, "producer");
            String schemaVersion = textValue(root, "schema_version");
            String correlationId = textValue(root, "correlation_id");
            String traceId = textValue(root, "trace_id");
            JsonNode data = Objects.requireNonNull(root.get("data"), "Event payload missing data node");
            return new IdentityEventEnvelope(id, type, occurredAt, producer, schemaVersion, correlationId, traceId,
                    data);
        }

        private static String textValue(JsonNode node, String field) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                return null;
            }
            if (value.isTextual()) {
                return value.asText();
            }
            return value.toString();
        }

        private static Instant parseInstant(JsonNode node) {
            if (node == null || node.isNull()) {
                return null;
            }
            try {
                if (node.isTextual()) {
                    return Instant.parse(node.asText());
                }
                return Instant.parse(node.toString().replace("\"", ""));
            } catch (Exception ex) {
                throw new IllegalStateException("Unable to parse occurred_at timestamp", ex);
            }
        }
    }
}
