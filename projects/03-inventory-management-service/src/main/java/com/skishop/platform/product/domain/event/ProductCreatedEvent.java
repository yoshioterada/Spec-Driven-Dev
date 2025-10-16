package com.skishop.platform.product.domain.event;

public record ProductCreatedEvent(String source, ProductEventPayload product, ProductChangeSet changeSet) {}
