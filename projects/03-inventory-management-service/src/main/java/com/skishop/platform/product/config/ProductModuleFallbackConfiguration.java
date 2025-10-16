package com.skishop.platform.product.config;

import com.skishop.platform.product.api.ProductReadFacade;
import com.skishop.platform.product.application.service.NoopProductReadFacade;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ProductModuleFallbackConfiguration {

    @Bean
    @ConditionalOnMissingBean(ProductReadFacade.class)
    public ProductReadFacade noopProductReadFacade() {
        return new NoopProductReadFacade();
    }
}
