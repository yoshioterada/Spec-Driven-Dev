package com.skishop.platform.usermanagement.application;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class FeatureFlagService {

    private final Environment environment;

    public FeatureFlagService(Environment environment) {
        this.environment = environment;
    }

    public boolean isEnabled(String flagKey) {
        String property = environment.getProperty("features." + flagKey);
        return property != null && Boolean.parseBoolean(property);
    }
}
