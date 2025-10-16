package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.config.InventoryReplenishmentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ReplenishmentSuggestionJob {

    private static final Logger log = LoggerFactory.getLogger(ReplenishmentSuggestionJob.class);

    private final ReplenishmentSuggestionService suggestionService;
    private final InventoryReplenishmentProperties properties;

    public ReplenishmentSuggestionJob(
            ReplenishmentSuggestionService suggestionService, InventoryReplenishmentProperties properties) {
        this.suggestionService = suggestionService;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${inventory.replenishment.evaluation-interval:PT10M}")
    public void refreshSuggestions() {
        if (!properties.isEnabled()) {
            return;
        }
        log.debug("Evaluating replenishment suggestions");
        suggestionService.evaluateAll();
    }
}
