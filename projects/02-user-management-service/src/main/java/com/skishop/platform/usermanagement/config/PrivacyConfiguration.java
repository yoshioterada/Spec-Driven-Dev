package com.skishop.platform.usermanagement.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({PrivacyBatchProperties.class, ContactBounceProperties.class})
public class PrivacyConfiguration {
}
