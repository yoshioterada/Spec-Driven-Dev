package com.skishop.platform.aiadvise.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * Domain service for calculating size guidance using biomechanics heuristics
 * and available telemetry. Implements sizing recommendations based on customer
 * profile attributes and product SKU characteristics.
 * 
 * Referenced in specification section 4.1.2
 */
@Service
public class SizingAdvisorService {
    
    private static final Logger log = LoggerFactory.getLogger(SizingAdvisorService.class);
    
    /**
     * Provides sizing advice based on customer profile and SKU attributes
     * 
     * @param customerHash Hashed customer identifier
     * @param preferenceWeights Customer preference profile weights
     * @param skuAttributes Product SKU attributes including dimensions and specifications
     * @return Sizing advice with recommended size and confidence score
     */
    public SizingAdvice advise(String customerHash, Map<String, Double> preferenceWeights, Map<String, Object> skuAttributes) {
        log.debug("Calculating sizing advice for customer hash: {}", customerHash.substring(0, 8));
        
        // Extract relevant sizing attributes
        String category = (String) skuAttributes.getOrDefault("category", "unknown");
        Double length = (Double) skuAttributes.get("length");
        Double width = (Double) skuAttributes.get("width");
        
        // Extract customer preferences for sizing
        Double heightPreference = preferenceWeights.getOrDefault("height", 170.0); // cm
        Double weightPreference = preferenceWeights.getOrDefault("weight", 70.0);  // kg
        Double experienceLevel = preferenceWeights.getOrDefault("experience", 0.5); // 0-1 scale
        
        // Calculate recommended size based on biomechanics heuristics
        String recommendedSize = calculateSize(category, heightPreference, weightPreference, experienceLevel, length, width);
        double confidence = calculateConfidence(preferenceWeights, skuAttributes);
        
        log.debug("Sizing recommendation: {} with confidence {}", recommendedSize, confidence);
        
        return new SizingAdvice(recommendedSize, confidence, buildRationale(category, recommendedSize));
    }
    
    private String calculateSize(String category, Double height, Double weight, Double experience, 
                                 Double productLength, Double productWidth) {
        // Biomechanics-based sizing heuristics
        switch (category.toLowerCase()) {
            case "skis":
                return calculateSkiSize(height, weight, experience);
            case "boots":
                return calculateBootSize(height, weight);
            case "snowboard":
                return calculateSnowboardSize(height, weight, experience);
            case "bindings":
                return "adjustable"; // Most bindings are adjustable
            default:
                return "standard";
        }
    }
    
    private String calculateSkiSize(Double height, Double weight, Double experience) {
        // Beginner: height - 10cm, Intermediate: height - 5cm, Advanced: height to height + 5cm
        double baseLength = height - 10 + (experience * 15);
        
        // Adjust for weight
        if (weight > 80) {
            baseLength += 5;
        } else if (weight < 60) {
            baseLength -= 5;
        }
        
        return String.format("%.0fcm", baseLength);
    }
    
    private String calculateBootSize(Double height, Double weight) {
        // Simple heuristic: approximate foot length based on height
        double footLength = height * 0.15; // Approximate correlation
        double mondopoint = footLength;
        return String.format("%.1f MP", mondopoint);
    }
    
    private String calculateSnowboardSize(Double height, Double weight, Double experience) {
        // Snowboard sizing: typically chin to nose height for beginners, nose to forehead for advanced
        double baseLength = height * 0.88 + (experience * 10);
        
        // Adjust for weight
        if (weight > 80) {
            baseLength += 3;
        } else if (weight < 60) {
            baseLength -= 3;
        }
        
        return String.format("%.0fcm", baseLength);
    }
    
    private double calculateConfidence(Map<String, Double> preferenceWeights, Map<String, Object> skuAttributes) {
        // Confidence based on availability of preference data
        int availablePreferences = 0;
        int totalPreferences = 3; // height, weight, experience
        
        if (preferenceWeights.containsKey("height")) availablePreferences++;
        if (preferenceWeights.containsKey("weight")) availablePreferences++;
        if (preferenceWeights.containsKey("experience")) availablePreferences++;
        
        double baseConfidence = (double) availablePreferences / totalPreferences;
        
        // Boost confidence if SKU has detailed attributes
        if (skuAttributes.containsKey("length") && skuAttributes.containsKey("width")) {
            baseConfidence = Math.min(1.0, baseConfidence + 0.1);
        }
        
        return baseConfidence;
    }
    
    private String buildRationale(String category, String recommendedSize) {
        return String.format("Recommended %s size based on biomechanics profile and %s characteristics", 
                             recommendedSize, category);
    }
    
    /**
     * Value object representing sizing advice
     */
    public static class SizingAdvice {
        private final String recommendedSize;
        private final double confidence;
        private final String rationale;
        
        public SizingAdvice(String recommendedSize, double confidence, String rationale) {
            this.recommendedSize = recommendedSize;
            this.confidence = confidence;
            this.rationale = rationale;
        }
        
        public String getRecommendedSize() {
            return recommendedSize;
        }
        
        public double getConfidence() {
            return confidence;
        }
        
        public String getRationale() {
            return rationale;
        }
    }
}
