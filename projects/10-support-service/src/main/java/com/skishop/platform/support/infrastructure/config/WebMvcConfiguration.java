package com.skishop.platform.support.infrastructure.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC configuration to register interceptors.
 */
@Configuration
public class WebMvcConfiguration implements WebMvcConfigurer {

    private final ReadOnlyModeInterceptor readOnlyModeInterceptor;

    public WebMvcConfiguration(ReadOnlyModeInterceptor readOnlyModeInterceptor) {
        this.readOnlyModeInterceptor = readOnlyModeInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(readOnlyModeInterceptor)
                .addPathPatterns("/api/v1/support/**");
    }
}
