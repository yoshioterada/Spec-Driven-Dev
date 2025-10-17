package com.skishop.platform.aiadvise.service;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Domain service that consumes weather APIs and caches resort conditions
 * for prompt context enrichment. Provides current conditions, forecasts,
 * and ski advisories for recommendation personalization.
 * 
 * Referenced in specification section 4.1.2
 */
@Service
public class ResortInsightService {
    
    private static final Logger log = LoggerFactory.getLogger(ResortInsightService.class);
    private static final String CIRCUIT_BREAKER_NAME = "weatherApi";
    
    /**
     * Retrieves current resort conditions and weather brief
     * with caching for performance
     * 
     * @param resortCode Resort identifier code
     * @return Resort insight with weather conditions and recommendations
     */
    @CircuitBreaker(name = CIRCUIT_BREAKER_NAME, fallbackMethod = "getResortBriefFallback")
    @Retry(name = "weatherApi")
    @Cacheable(value = "resortInsights", key = "#resortCode", unless = "#result == null")
    public ResortInsight getResortBrief(String resortCode) {
        log.debug("Fetching resort conditions for: {}", resortCode);
        
        // In production, this would call external weather API
        // For now, return simulated data with realistic conditions
        return fetchFromWeatherApi(resortCode);
    }
    
    /**
     * Simulates weather API call - in production would integrate with
     * actual weather service providers (e.g., OpenWeatherMap, NOAA)
     */
    private ResortInsight fetchFromWeatherApi(String resortCode) {
        // Simulate API call delay
        try {
            Thread.sleep(50); // Simulate network latency
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        
        // Simulated weather data based on resort code
        Map<String, ResortInsight> mockData = createMockResortData();
        
        ResortInsight insight = mockData.getOrDefault(resortCode, createDefaultInsight(resortCode));
        log.debug("Retrieved conditions for {}: {}, Snow depth: {}cm", 
                  resortCode, insight.getConditions(), insight.getSnowDepthCm());
        
        return insight;
    }
    
    /**
     * Fallback method when weather API is unavailable
     */
    private ResortInsight getResortBriefFallback(String resortCode, Exception ex) {
        log.warn("Weather API unavailable for resort {}, using fallback data: {}", 
                 resortCode, ex.getMessage());
        
        return new ResortInsight(
            resortCode,
            "Unknown",
            0.0,
            0.0,
            0,
            "Weather data temporarily unavailable",
            "Consult on-site conditions before heading out",
            LocalDateTime.now(),
            true // Indicates fallback data
        );
    }
    
    private Map<String, ResortInsight> createMockResortData() {
        Map<String, ResortInsight> data = new HashMap<>();
        
        data.put("WHISTLER", new ResortInsight(
            "WHISTLER",
            "Powder",
            -5.0,
            25.0,
            180,
            "Fresh powder with excellent visibility",
            "Great conditions for all skill levels. Upper mountain has deep powder.",
            LocalDateTime.now(),
            false
        ));
        
        data.put("VAIL", new ResortInsight(
            "VAIL",
            "Groomed",
            -2.0,
            15.0,
            120,
            "Well-groomed runs with light snowfall",
            "Ideal for intermediate skiers. Back bowls opening at 10 AM.",
            LocalDateTime.now(),
            false
        ));
        
        data.put("ASPEN", new ResortInsight(
            "ASPEN",
            "Packed",
            1.0,
            5.0,
            95,
            "Packed powder with sunny skies",
            "Firm conditions in morning, softening afternoon. Consider earlier start.",
            LocalDateTime.now(),
            false
        ));
        
        data.put("JACKSON", new ResortInsight(
            "JACKSON",
            "Variable",
            -8.0,
            40.0,
            220,
            "Heavy snowfall with low visibility",
            "Advanced terrain only. Avalanche warnings in backcountry areas.",
            LocalDateTime.now(),
            false
        ));
        
        return data;
    }
    
    private ResortInsight createDefaultInsight(String resortCode) {
        return new ResortInsight(
            resortCode,
            "Fair",
            0.0,
            10.0,
            100,
            "Standard winter conditions",
            "Check resort website for current conditions and trail status",
            LocalDateTime.now(),
            false
        );
    }
    
    /**
     * Value object representing resort insight data
     */
    public static class ResortInsight {
        private final String resortCode;
        private final String conditions;
        private final double temperatureCelsius;
        private final double windSpeedKmh;
        private final int snowDepthCm;
        private final String summary;
        private final String advisory;
        private final LocalDateTime updatedAt;
        private final boolean fallbackData;
        
        public ResortInsight(String resortCode, String conditions, double temperatureCelsius,
                           double windSpeedKmh, int snowDepthCm, String summary, 
                           String advisory, LocalDateTime updatedAt, boolean fallbackData) {
            this.resortCode = resortCode;
            this.conditions = conditions;
            this.temperatureCelsius = temperatureCelsius;
            this.windSpeedKmh = windSpeedKmh;
            this.snowDepthCm = snowDepthCm;
            this.summary = summary;
            this.advisory = advisory;
            this.updatedAt = updatedAt;
            this.fallbackData = fallbackData;
        }
        
        public String getResortCode() {
            return resortCode;
        }
        
        public String getConditions() {
            return conditions;
        }
        
        public double getTemperatureCelsius() {
            return temperatureCelsius;
        }
        
        public double getWindSpeedKmh() {
            return windSpeedKmh;
        }
        
        public int getSnowDepthCm() {
            return snowDepthCm;
        }
        
        public String getSummary() {
            return summary;
        }
        
        public String getAdvisory() {
            return advisory;
        }
        
        public LocalDateTime getUpdatedAt() {
            return updatedAt;
        }
        
        public boolean isFallbackData() {
            return fallbackData;
        }
        
        @Override
        public String toString() {
            return String.format("ResortInsight{resort='%s', conditions='%s', temp=%.1f°C, snow=%dcm}",
                               resortCode, conditions, temperatureCelsius, snowDepthCm);
        }
    }
}
