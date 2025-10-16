package com.skishop.platform.cart;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Payment Cart Service Application - Manages shopping cart lifecycle, checkout orchestration,
 * and multi-tender payment intents for the Ski Shop E-commerce Platform.
 */
@SpringBootApplication
@EnableCaching
@EnableJpaAuditing
@EnableScheduling
public class PaymentCartServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentCartServiceApplication.class, args);
    }
}
