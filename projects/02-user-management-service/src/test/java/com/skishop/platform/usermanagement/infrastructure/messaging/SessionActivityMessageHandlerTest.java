package com.skishop.platform.usermanagement.infrastructure.messaging;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.azure.core.util.BinaryData;
import com.azure.messaging.servicebus.ServiceBusReceivedMessage;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.application.SessionActivityApplicationService;
import com.skishop.platform.usermanagement.application.SessionActivityApplicationService.AuthenticationFailureEvent;
import com.skishop.platform.usermanagement.application.SessionActivityApplicationService.SessionEstablishedEvent;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SessionActivityMessageHandlerTest {

    private static final String SESSION_ESTABLISHED_PAYLOAD =
                        """
                        {
                            "type": "Identity.User.SessionEstablished",
                            "occurred_at": "2025-10-02T06:15:30Z",
                            "data": {
                                "userId": "user-123",
                                "sessionId": "session-456",
                                "issuedAt": "2025-10-02T06:15:00Z",
                                "deviceHash": "device-hash-1"
                            }
                        }
                        """;

    private static final String AUTH_FAILURE_PAYLOAD =
                        """
                        {
                            "type": "Identity.User.AuthenticationFailed",
                            "data": {
                                "userId": "user-321",
                                "occurredAt": "2025-10-02T06:14:00Z",
                                "reason": "otp-invalid"
                            }
                        }
                        """;

    @Mock
    private SessionActivityApplicationService sessionActivityService;

    private SessionActivityMessageHandler handler;

    @BeforeEach
    void setUp() {
        handler = new SessionActivityMessageHandler(new ObjectMapper(), sessionActivityService);
    }

    @Test
    void processMessage_invokesSessionEstablishedHandler() {
        ServiceBusReceivedMessageContext context = mock(ServiceBusReceivedMessageContext.class, Answers.RETURNS_DEEP_STUBS);
        ServiceBusReceivedMessage message = mock(ServiceBusReceivedMessage.class);
        when(context.getMessage()).thenReturn(message);
        when(message.getBody()).thenReturn(BinaryData.fromString(SESSION_ESTABLISHED_PAYLOAD));

        handler.processMessage(context);

        verify(sessionActivityService)
                .handleSessionEstablished(argThat(event -> matchesSessionEstablished(event, "user-123", "session-456")));
        verify(context).complete();
    }

    @Test
    void processMessage_invokesAuthenticationFailureHandler() {
        ServiceBusReceivedMessageContext context = mock(ServiceBusReceivedMessageContext.class, Answers.RETURNS_DEEP_STUBS);
        ServiceBusReceivedMessage message = mock(ServiceBusReceivedMessage.class);
        when(context.getMessage()).thenReturn(message);
        when(message.getBody()).thenReturn(BinaryData.fromString(AUTH_FAILURE_PAYLOAD));

        handler.processMessage(context);

        verify(sessionActivityService)
                .handleAuthenticationFailure(argThat(event -> matchesAuthenticationFailure(event, "user-321")));
        verify(context).complete();
    }

    @Test
    void processMessage_missingTypeAbandonsMessage() {
        ServiceBusReceivedMessageContext context = mock(ServiceBusReceivedMessageContext.class, Answers.RETURNS_DEEP_STUBS);
        ServiceBusReceivedMessage message = mock(ServiceBusReceivedMessage.class);
        when(context.getMessage()).thenReturn(message);
        when(message.getBody()).thenReturn(BinaryData.fromString("{}"));

        handler.processMessage(context);

        verify(context).abandon();
        verifyNoInteractions(sessionActivityService);
    }

    private boolean matchesSessionEstablished(SessionEstablishedEvent event, String userId, String sessionId) {
        return event.userId().equals(userId)
                && event.sessionId().equals(sessionId)
                && event.issuedAt().equals(OffsetDateTime.parse("2025-10-02T06:15:00Z"));
    }

    private boolean matchesAuthenticationFailure(AuthenticationFailureEvent event, String userId) {
        return event.userId().equals(userId)
                && event.reason().equals("otp-invalid")
                && event.occurredAt().equals(OffsetDateTime.parse("2025-10-02T06:14:00Z"));
    }
}
