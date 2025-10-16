package com.skishop.platform.authentication.messaging;

import com.azure.messaging.servicebus.ServiceBusErrorContext;
import java.util.Objects;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class IdentityUserEventErrorHandler implements Consumer<ServiceBusErrorContext> {

    private static final Logger log = LoggerFactory.getLogger(IdentityUserEventErrorHandler.class);

    @Override
    public void accept(ServiceBusErrorContext context) {
        Objects.requireNonNull(context, "context must not be null");
        if (context.getException() != null) {
            log.error("Identity user event processor encountered error within namespace={} entityPath={} reason={}",
                    context.getFullyQualifiedNamespace(), context.getEntityPath(), context.getException().getMessage(),
                    context.getException());
        } else {
            log.error("Identity user event processor encountered unknown error for namespace={} entityPath={} with null exception",
                    context.getFullyQualifiedNamespace(), context.getEntityPath());
        }
    }
}
