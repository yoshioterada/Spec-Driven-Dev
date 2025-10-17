package com.skishop.platform.delivery.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.delivery.api.dto.CarrierWebhookRequest;
import com.skishop.platform.delivery.infrastructure.webhook.CarrierWebhookService;
import com.skishop.platform.delivery.infrastructure.webhook.WebhookSignatureValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/webhooks/carriers")
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(prefix = "delivery.webhooks", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CarrierWebhookController {
    
    private final CarrierWebhookService carrierWebhookService;
    private final WebhookSignatureValidator signatureValidator;
    private final ObjectMapper objectMapper;
    
    /**
     * Webhook ingestion endpoint for carrier status updates
     * 
     * @param carrierName The carrier name (e.g., fedex, ups, dhl, usps)
     * @param request The webhook payload
     * @param signature HMAC-SHA256 signature from X-Webhook-Signature header
     * @param keyId Key ID from X-Webhook-Key-Id header (for key rotation)
     * @return 200 OK if processed successfully, 401 if signature invalid, 409 if duplicate
     */
    @PostMapping("/{carrierName}")
    public ResponseEntity<String> receiveWebhook(
            @PathVariable String carrierName,
            @RequestBody CarrierWebhookRequest request,
            @RequestHeader(value = "X-Webhook-Signature", required = false) String signature,
            @RequestHeader(value = "X-Webhook-Key-Id", required = false) String keyId) {
        
        try {
            log.info("Received webhook from carrier {} with ID {}", carrierName, request.getWebhookId());
            
            // Validate signature
            String payloadString = objectMapper.writeValueAsString(request);
            if (!signatureValidator.validateSignature(payloadString, signature, keyId)) {
                log.warn("Invalid webhook signature for webhook ID {}", request.getWebhookId());
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
            }
            
            // Process webhook (includes idempotency check)
            try {
                carrierWebhookService.processWebhook(
                    request.getWebhookId(),
                    carrierName,
                    request.getEventType(),
                    request.getPayload(),
                    signature,
                    keyId
                );
                
                return ResponseEntity.ok("Webhook processed successfully");
                
            } catch (RuntimeException e) {
                if (e.getMessage().contains("already processed")) {
                    log.info("Duplicate webhook {}, returning 409", request.getWebhookId());
                    return ResponseEntity.status(HttpStatus.CONFLICT).body("Webhook already processed");
                }
                throw e;
            }
            
        } catch (Exception e) {
            log.error("Error processing webhook from carrier {}", carrierName, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body("Error processing webhook: " + e.getMessage());
        }
    }
}
