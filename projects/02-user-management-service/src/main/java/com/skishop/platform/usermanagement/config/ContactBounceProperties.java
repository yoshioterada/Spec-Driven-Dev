package com.skishop.platform.usermanagement.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "notification.contact-bounce")
public class ContactBounceProperties {

    private Duration reverifyDelay = Duration.ofHours(24);

    public Duration getReverifyDelay() {
        return reverifyDelay;
    }

    public void setReverifyDelay(Duration reverifyDelay) {
        this.reverifyDelay = reverifyDelay;
    }
}
