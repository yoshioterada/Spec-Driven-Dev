package com.skishop.platform.product.domain.event;

public record ProductUpdatedEvent(String source, ProductEventPayload product, ProductChangeSet changeSet) {}
