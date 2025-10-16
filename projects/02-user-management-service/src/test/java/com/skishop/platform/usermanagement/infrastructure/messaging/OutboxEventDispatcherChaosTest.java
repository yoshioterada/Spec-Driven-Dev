package com.skishop.platform.usermanagement.infrastructure.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.azure.messaging.servicebus.ServiceBusErrorSource;
import com.azure.messaging.servicebus.ServiceBusException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.domain.model.OutboxEvent;
import com.skishop.platform.usermanagement.domain.model.OutboxEventStatus;
import com.skishop.platform.usermanagement.domain.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("chaos")
class OutboxEventDispatcherChaosTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(OffsetDateTime.parse("2025-10-02T00:00:00Z").toInstant(), ZoneOffset.UTC);

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private OutboxSendGateway outboxSendGateway;

    private AzureServiceBusProperties properties;

    private OutboxEventDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        properties = new AzureServiceBusProperties();
        properties.getPublisher().setEnabled(true);
        properties.getPublisher().setBatchSize(10);
        properties.getPublisher().setMaxRetries(1);
        properties.getTopics().setProfile("user.profile.v1");
        dispatcher = new OutboxEventDispatcher(outboxEventRepository, outboxSendGateway, properties, new ObjectMapper(), FIXED_CLOCK);
    }

    @Test
    void dispatchOnce_marksEventFailedWhenServiceBusIsUnavailable() throws Exception {
        OutboxEvent event = new OutboxEvent(
                "01JAB00000000000000000000",
                "Profile",
                "profile-123",
                "User.Profile.Updated",
                "{\"id\":\"profile-123\"}",
                null,
                OffsetDateTime.now(FIXED_CLOCK),
                "sig-value",
                "sig-key-1");

        when(outboxEventRepository.lockPendingEvents(10)).thenReturn(List.of(event));
        when(outboxEventRepository.findByIdForUpdate(event.getId())).thenReturn(Optional.of(event));
    doThrow(new ServiceBusException(new RuntimeException("Service Bus namespace unavailable"), ServiceBusErrorSource.SEND))
                .when(outboxSendGateway)
                .send(event, properties.getTopics().getProfile());

        dispatcher.dispatchOnce();

        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.FAILED);
        assertThat(event.getLastError()).contains("namespace unavailable");
        verify(outboxEventRepository).findByIdForUpdate(event.getId());
    }
}
