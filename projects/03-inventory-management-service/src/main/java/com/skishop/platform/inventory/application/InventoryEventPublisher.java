package com.skishop.platform.inventory.application;

public interface InventoryEventPublisher {

    void publish(String eventType, String payload, String traceId);
}
