package com.skishop.platform.point.infrastructure;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

@Component
public class IdempotencyInterceptor implements HandlerInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(IdempotencyInterceptor.class);
    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final IdempotencyService idempotencyService;

    public IdempotencyInterceptor(IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        // Only apply to mutating operations (POST, PUT, DELETE)
        String method = request.getMethod();
        if (!HttpMethod.POST.matches(method) && !HttpMethod.PUT.matches(method) && !HttpMethod.DELETE.matches(method)) {
            return true;
        }

        String idempotencyKey = request.getHeader(IDEMPOTENCY_KEY_HEADER);
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            // Idempotency key is optional but recommended
            logger.debug("No idempotency key provided for {} {}", method, request.getRequestURI());
            return true;
        }

        // Check if request was already processed
        var cachedResponse = idempotencyService.getResponse(idempotencyKey);
        if (cachedResponse.isPresent()) {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType("application/json");
            response.getWriter().write(cachedResponse.get());
            logger.info("Returning cached response for idempotency key: {}", idempotencyKey);
            return false; // Stop processing
        }

        // Try to acquire lock to prevent concurrent duplicate requests
        if (!idempotencyService.tryLock(idempotencyKey)) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            response.setContentType("application/problem+json");
            response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Request in progress\",\"status\":409,\"detail\":\"A request with this idempotency key is already being processed\"}");
            logger.warn("Duplicate concurrent request detected for idempotency key: {}", idempotencyKey);
            return false;
        }

        // Store key in request attribute for later use in response
        request.setAttribute("idempotencyKey", idempotencyKey);
        return true;
    }
}
