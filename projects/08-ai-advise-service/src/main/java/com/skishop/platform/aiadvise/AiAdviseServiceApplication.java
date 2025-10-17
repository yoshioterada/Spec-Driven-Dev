package com.skishop.platform.aiadvise;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * AI Advise Service Application - Provides personalized gear and resort guidance
 * leveraging LangChain4j and Azure OpenAI.
 */
@SpringBootApplication
@EnableJpaAuditing
@EnableCaching
@EnableAsync
public class AiAdviseServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiAdviseServiceApplication.class, args);
    }
}
