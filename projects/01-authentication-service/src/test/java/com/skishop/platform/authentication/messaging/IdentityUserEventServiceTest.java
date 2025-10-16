package com.skishop.platform.authentication.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.azure.core.util.BinaryData;
import com.azure.messaging.servicebus.ServiceBusReceivedMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skishop.platform.authentication.application.OutboxService;
import com.skishop.platform.authentication.config.IdentityEventsProperties;
import com.skishop.platform.authentication.config.MfaProperties;
import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.model.InboundEventLog;
import com.skishop.platform.authentication.domain.model.MfaMethod;
import com.skishop.platform.authentication.domain.model.MfaMethodType;
import com.skishop.platform.authentication.domain.model.MfaStatus;
import com.skishop.platform.authentication.domain.model.RefreshToken;
import com.skishop.platform.authentication.domain.repository.InboundEventLogRepository;
import com.skishop.platform.authentication.domain.repository.MfaMethodRepository;
import com.skishop.platform.authentication.domain.repository.SessionRepository;
import com.skishop.platform.authentication.support.RedisTokenSafetyService;
import com.skishop.platform.authentication.support.TokenHash;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IdentityUserEventServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2024-03-10T10:15:30Z");
    private static final String USER_ID = "01HAR6JVPY0FN7A4M9E6D3X8QZ";

    @Mock
    private InboundEventLogRepository inboundEventLogRepository;

    @Mock
    private SessionRepository sessionRepository;

    @Mock
    private MfaMethodRepository mfaMethodRepository;

    @Mock
    private OutboxService outboxService;

    @Mock
    private RedisTokenSafetyService tokenSafetyService;

    private IdentityUserEventService service;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules().build();
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        MfaProperties mfaProperties = new MfaProperties(
                "SkiShop",
                Base64.getEncoder().encodeToString("0123456789ABCDEF0123456789ABCDEF".getBytes(StandardCharsets.UTF_8)),
                32,
                6,
                Duration.ofSeconds(30),
                1,
                10,
                6);
        IdentityEventsProperties identityEventsProperties = new IdentityEventsProperties();
        identityEventsProperties.setSubscriptionName("authentication-service");

        lenient().when(inboundEventLogRepository.save(any(InboundEventLog.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(sessionRepository.save(any(AuthSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(mfaMethodRepository.save(any(MfaMethod.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(mfaMethodRepository.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service = new IdentityUserEventService(
                objectMapper,
                inboundEventLogRepository,
                sessionRepository,
                mfaMethodRepository,
                outboxService,
                tokenSafetyService,
                new TokenHash(),
                clock,
                mfaProperties,
                identityEventsProperties);
    }

    @Test
    void shouldCreatePendingMfaStubOnUserCreatedEvent() {
        when(inboundEventLogRepository.existsById("evt-created"))
                .thenReturn(false);
        when(mfaMethodRepository.findByUserIdAndTypeAndStatusNot(USER_ID, MfaMethodType.TOTP, MfaStatus.DISABLED))
                .thenReturn(Optional.empty());

        ServiceBusReceivedMessage message = message(
                "evt-created",
                "Identity.User.Created",
                data -> {
                    data.put("userId", USER_ID);
                    data.put("createdAt", FIXED_NOW.minusSeconds(30).toString());
                    data.putArray("roles").add("customer").add("support");
                });

        service.process(message);

        ArgumentCaptor<MfaMethod> methodCaptor = ArgumentCaptor.forClass(MfaMethod.class);
        verify(mfaMethodRepository).save(methodCaptor.capture());
        MfaMethod method = methodCaptor.getValue();
        assertThat(method.getUserId()).isEqualTo(USER_ID);
        assertThat(method.getType()).isEqualTo(MfaMethodType.TOTP);
        assertThat(method.getStatus()).isEqualTo(MfaStatus.PENDING);
        assertThat(method.getIssuer()).isEqualTo("SkiShop");
        assertThat(method.getAuditEvents()).hasSize(1);

        ArgumentCaptor<InboundEventLog> logCaptor = ArgumentCaptor.forClass(InboundEventLog.class);
        verify(inboundEventLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getEventId()).isEqualTo("evt-created");
        assertThat(logCaptor.getValue().getEventType()).isEqualTo("Identity.User.Created");
    }

    @Test
    void shouldSkipProcessingWhenEventAlreadyHandled() {
        when(inboundEventLogRepository.existsById("evt-duplicate"))
                .thenReturn(true);

        ServiceBusReceivedMessage message = message(
                "evt-duplicate",
                "Identity.User.Created",
                data -> data.put("userId", USER_ID));

        service.process(message);

        verify(inboundEventLogRepository, never()).save(any());
        verifyNoInteractions(mfaMethodRepository);
        verifyNoInteractions(sessionRepository);
        verifyNoInteractions(outboxService);
    }

    @Test
    void shouldRevokeSessionsAndDisableMfaOnUserDisabledEvent() {
        when(inboundEventLogRepository.existsById("evt-disabled"))
                .thenReturn(false);

        AuthSession session = activeSession();
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setJwtId("refresh-jwt-1");
        refreshToken.setExpiresAt(FIXED_NOW.plus(Duration.ofDays(7)));
        session.addRefreshToken(refreshToken);

        MfaMethod activeMethod = mfaMethod("method-1", MfaStatus.ACTIVE);
        MfaMethod pendingMethod = mfaMethod("method-2", MfaStatus.PENDING);

        when(sessionRepository.findByUserIdAndRevokedFalseOrderByIssuedAtDesc(USER_ID))
                .thenReturn(List.of(session));
        when(mfaMethodRepository.findByUserIdAndStatusNot(USER_ID, MfaStatus.DISABLED))
                .thenReturn(List.of(activeMethod, pendingMethod));

        ServiceBusReceivedMessage message = message(
                "evt-disabled",
                "Identity.User.Disabled",
                data -> {
                    data.put("userId", USER_ID);
                    data.put("disabledAt", FIXED_NOW.toString());
                });

        service.process(message);

        verify(sessionRepository).save(session);
        verify(outboxService).enqueueSessionRevoked(eq(session), eq("ADMIN_OVERRIDE"));
        verify(tokenSafetyService, times(1)).blacklistRefreshToken("refresh-jwt-1");
        verify(mfaMethodRepository).saveAll(anyList());
        assertThat(activeMethod.getStatus()).isEqualTo(MfaStatus.DISABLED);
        assertThat(pendingMethod.getStatus()).isEqualTo(MfaStatus.DISABLED);

                verify(inboundEventLogRepository).save(any(InboundEventLog.class));
        }

        @Test
    void shouldPurgeArtifactsOnUserAnonymizedEvent() {
        when(inboundEventLogRepository.existsById("evt-anon"))
                .thenReturn(false);

        AuthSession activeSession = activeSession();
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setJwtId("refresh-anon-1");
        refreshToken.setExpiresAt(FIXED_NOW.plus(Duration.ofDays(1)));
        activeSession.addRefreshToken(refreshToken);

        AuthSession alreadyRevoked = activeSession();
        alreadyRevoked.revoke("manual", FIXED_NOW.minusSeconds(60));

        List<AuthSession> sessions = List.of(activeSession, alreadyRevoked);
        List<MfaMethod> methods = List.of(mfaMethod("method-3", MfaStatus.ACTIVE));

        when(sessionRepository.findByUserId(USER_ID)).thenReturn(sessions);
        when(mfaMethodRepository.findByUserId(USER_ID)).thenReturn(methods);

        ServiceBusReceivedMessage message = message(
                "evt-anon",
                "Identity.User.Anonymized",
                data -> {
                    data.put("userId", USER_ID);
                    data.put("anonymizedAt", FIXED_NOW.toString());
                });

        service.process(message);

        verify(sessionRepository).save(activeSession);
        verify(outboxService).enqueueSessionRevoked(eq(activeSession), eq("ADMIN_OVERRIDE"));
        verify(tokenSafetyService).blacklistRefreshToken("refresh-anon-1");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AuthSession>> sessionCaptor = ArgumentCaptor.forClass(List.class);
        verify(sessionRepository).deleteAllInBatch(sessionCaptor.capture());
        assertThat(sessionCaptor.getValue()).containsExactlyInAnyOrderElementsOf(sessions);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MfaMethod>> methodCaptor = ArgumentCaptor.forClass(List.class);
        verify(mfaMethodRepository).deleteAllInBatch(methodCaptor.capture());
        assertThat(methodCaptor.getValue()).containsExactlyInAnyOrderElementsOf(methods);

        verify(inboundEventLogRepository).save(any(InboundEventLog.class));
    }

    private ServiceBusReceivedMessage message(String eventId, String eventType, Consumer<ObjectNode> dataCustomizer) {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("id", eventId);
            root.put("type", eventType);
            root.put("occurred_at", FIXED_NOW.minusSeconds(5).toString());
            root.put("producer", "identity-service");
            root.put("schema_version", "1.0");
            root.put("correlation_id", UUID.randomUUID().toString());
            root.put("trace_id", UUID.randomUUID().toString());
            ObjectNode data = objectMapper.createObjectNode();
            dataCustomizer.accept(data);
            root.set("data", data);

            BinaryData body = BinaryData.fromString(objectMapper.writeValueAsString(root));
            ServiceBusReceivedMessage message = mock(ServiceBusReceivedMessage.class);
            when(message.getBody()).thenReturn(body);
            return message;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to build test message", ex);
        }
    }

    private AuthSession activeSession() {
        AuthSession session = new AuthSession();
        session.setId(UUID.randomUUID().toString().substring(0, 26));
        session.setUserId(USER_ID);
        session.setDeviceHash("device-hash");
        session.setIssuedAt(FIXED_NOW.minusSeconds(120));
        session.setExpiresAt(FIXED_NOW.plusSeconds(3600));
        session.markActive();
        return session;
    }

    private MfaMethod mfaMethod(String id, MfaStatus status) {
        MfaMethod method = new MfaMethod();
        method.setId(id);
        method.setUserId(USER_ID);
        method.setType(MfaMethodType.TOTP);
        method.setStatus(status);
        method.setIssuer("SkiShop");
        method.setAccountName(USER_ID);
        return method;
    }
}
