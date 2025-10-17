package com.skishop.platform.support.infrastructure.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Interceptor to enforce read-only mode when SAFE_SUPPORT_READ_ONLY_MODE is enabled.
 * Blocks all mutation operations (POST, PUT, PATCH, DELETE) during incidents.
 */
@Component
public class ReadOnlyModeInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ReadOnlyModeInterceptor.class);

    @Value("${support.feature-flags.read-only-mode:false}")
    private boolean readOnlyModeEnabled;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!readOnlyModeEnabled) {
            return true;
        }

        String method = request.getMethod();
        
        // Allow read operations
        if (HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method) || HttpMethod.OPTIONS.matches(method)) {
            return true;
        }

        // Block mutation operations
        log.warn("Blocked {} request to {} due to read-only mode", method, request.getRequestURI());
        
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setContentType("application/problem+json");
        response.getWriter().write(String.format(
            "{\"type\":\"about:blank\",\"title\":\"Service Unavailable\"," +
            "\"status\":503,\"detail\":\"Service is in read-only mode for maintenance\"," +
            "\"instance\":\"%s\"}", 
            request.getRequestURI()
        ));
        
        return false;
    }

    public boolean isReadOnlyModeEnabled() {
        return readOnlyModeEnabled;
    }

    public void setReadOnlyModeEnabled(boolean enabled) {
        this.readOnlyModeEnabled = enabled;
        log.info("Read-only mode {}", enabled ? "ENABLED" : "DISABLED");
    }
}
