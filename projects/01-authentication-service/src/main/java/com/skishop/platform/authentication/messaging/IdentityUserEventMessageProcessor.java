package com.skishop.platform.authentication.messaging;

import com.azure.messaging.servicebus.ServiceBusReceivedMessage;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import java.util.Objects;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class IdentityUserEventMessageProcessor implements Consumer<ServiceBusReceivedMessageContext> {

    private static final Logger log = LoggerFactory.getLogger(IdentityUserEventMessageProcessor.class);

    private final IdentityUserEventService identityUserEventService;

    public IdentityUserEventMessageProcessor(IdentityUserEventService identityUserEventService) {
        this.identityUserEventService = Objects.requireNonNull(identityUserEventService,
                "identityUserEventService must not be null");
    }

    @Override
    public void accept(ServiceBusReceivedMessageContext context) {
        ServiceBusReceivedMessage message = context.getMessage();
        try {
            identityUserEventService.process(message);
            context.complete();
        } catch (Exception ex) {
            log.warn("Failed to process identity user event messageId={} deliveryCount={} reason={}",
                    message.getMessageId(), message.getDeliveryCount(), ex.getMessage(), ex);
            context.abandon();
        }
    }
}
