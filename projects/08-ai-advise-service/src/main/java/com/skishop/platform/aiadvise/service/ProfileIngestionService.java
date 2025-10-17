package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.BehaviorEvent;
import com.skishop.platform.aiadvise.domain.OutboxMessage;
import com.skishop.platform.aiadvise.domain.RecommendationProfile;
import com.skishop.platform.aiadvise.event.InventoryStockAdjustedEvent;
import com.skishop.platform.aiadvise.event.OrderCreatedEvent;
import com.skishop.platform.aiadvise.repository.BehaviorEventRepository;
import com.skishop.platform.aiadvise.repository.OutboxMessageRepository;
import com.skishop.platform.aiadvise.repository.RecommendationProfileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

/**
 * Service for processing incoming domain events and updating recommendation profiles.
 */
@Service
public class ProfileIngestionService {

    private static final Logger logger = LoggerFactory.getLogger(ProfileIngestionService.class);

    private final RecommendationProfileRepository profileRepository;
    private final BehaviorEventRepository behaviorEventRepository;
    private final OutboxMessageRepository outboxRepository;

    public ProfileIngestionService(
            RecommendationProfileRepository profileRepository,
            BehaviorEventRepository behaviorEventRepository,
            OutboxMessageRepository outboxRepository) {
        this.profileRepository = profileRepository;
        this.behaviorEventRepository = behaviorEventRepository;
        this.outboxRepository = outboxRepository;
    }

    @Transactional
    public void processOrderCreatedEvent(OrderCreatedEvent event) {
        String customerHash = event.payload().customerHash();
        
        logger.debug("Processing Order.Order.Created event for customer hash: {}", customerHash);

        // Get or create profile
        RecommendationProfile profile = profileRepository
            .findByCustomerHash(customerHash)
            .orElseGet(() -> {
                RecommendationProfile newProfile = new RecommendationProfile(customerHash);
                return profileRepository.save(newProfile);
            });

        // Create behavior event
        BehaviorEvent behaviorEvent = new BehaviorEvent(profile.getId(), "ORDER_CREATED");
        behaviorEvent.addAttribute("orderId", event.payload().orderId());
        behaviorEvent.addAttribute("channel", event.payload().orderChannel());
        behaviorEvent.addAttribute("itemCount", String.valueOf(event.payload().lineItems().size()));
        behaviorEventRepository.save(behaviorEvent);

        // Update preference weights based on order
        event.payload().lineItems().forEach(item -> {
            String category = item.category();
            if (category != null) {
                Double currentWeight = profile.getPreferenceWeights().getOrDefault(category, 0.0);
                profile.updatePreferenceWeight(category, currentWeight + 1.0);
            }
        });
        profileRepository.save(profile);

        // Create outbox event for profile update
        Map<String, Object> outboxPayload = new HashMap<>();
        outboxPayload.put("profileId", profile.getId());
        outboxPayload.put("customerHash", customerHash);
        outboxPayload.put("eventTrigger", "ORDER_CREATED");
        outboxPayload.put("correlationId", event.correlationId());
        
        OutboxMessage outboxMessage = new OutboxMessage(
            "Recommendation.Model.ProfileUpdated",
            outboxPayload
        );
        outboxRepository.save(outboxMessage);

        logger.info("Profile updated for customer hash: {}, outbox message created", customerHash);
    }

    @Transactional
    public void processInventoryStockAdjustedEvent(InventoryStockAdjustedEvent event) {
        String skuId = event.payload().skuId();
        int availableQuantity = event.payload().availableQuantity();
        
        logger.debug("Processing Inventory.Stock.Adjusted event for SKU: {}, quantity: {}", 
                    skuId, availableQuantity);

        // For Phase 1, we just log this - in Phase 2 we'll use it for recommendations
        // This demonstrates event consumption is working
        
        logger.info("Inventory update processed for SKU: {}, available: {}", 
                   skuId, availableQuantity);
    }
}
