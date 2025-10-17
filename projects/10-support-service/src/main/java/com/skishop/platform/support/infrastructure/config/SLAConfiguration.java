package com.skishop.platform.support.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Map;

/**
 * Configuration properties for SLA timers based on severity.
 */
@Configuration
@ConfigurationProperties(prefix = "support.sla")
public class SLAConfiguration {

    private Map<String, Duration> response;
    private Map<String, Duration> resolution;

    public Duration getResponseSLA(String severity) {
        return response.getOrDefault(severity.toLowerCase(), Duration.ofHours(24));
    }

    public Duration getResolutionSLA(String severity) {
        return resolution.getOrDefault(severity.toLowerCase(), Duration.ofDays(3));
    }

    public Map<String, Duration> getResponse() {
        return response;
    }

    public void setResponse(Map<String, Duration> response) {
        this.response = response;
    }

    public Map<String, Duration> getResolution() {
        return resolution;
    }

    public void setResolution(Map<String, Duration> resolution) {
        this.resolution = resolution;
    }
}
