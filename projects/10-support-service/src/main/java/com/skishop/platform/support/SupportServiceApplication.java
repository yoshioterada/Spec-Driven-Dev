package com.skishop.platform.support;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Main application class for the Support Service.
 * Orchestrates customer and staff case management across defects, delivery exceptions,
 * tuning issues, and general inquiries.
 */
@SpringBootApplication
@EnableJpaAuditing
@EnableScheduling
public class SupportServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(SupportServiceApplication.class, args);
    }
}
