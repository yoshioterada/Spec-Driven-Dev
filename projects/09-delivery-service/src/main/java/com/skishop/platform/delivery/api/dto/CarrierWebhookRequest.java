package com.skishop.platform.delivery.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CarrierWebhookRequest {
    
    private String webhookId;
    private String eventType;
    private Map<String, Object> payload;
}
