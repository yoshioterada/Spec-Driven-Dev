package com.skishop.platform.cart.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.cart.service.IdempotencyService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Servlet filter for enforcing idempotency on mutating endpoints.
 * Intercepts requests with Idempotency-Key header and short-circuits duplicates.
 * 
 * Spec: §1.2, §4 - Idempotency enforcement with 30-minute TTL
 */
@Component
@Order(2) // After TracingFilter
public class IdempotencyFilter extends OncePerRequestFilter {
    
    private static final Logger log = LoggerFactory.getLogger(IdempotencyFilter.class);
    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final int MAX_PAYLOAD_SIZE = 100 * 1024; // 100KB limit
    
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;
    
    public IdempotencyFilter(IdempotencyService idempotencyService, ObjectMapper objectMapper) {
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }
    
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            jakarta.servlet.FilterChain filterChain) throws jakarta.servlet.ServletException, IOException {
        
        String idempotencyKey = request.getHeader(IDEMPOTENCY_KEY_HEADER);
        String method = request.getMethod();
        
        // Only apply to mutating methods with idempotency key
        if (idempotencyKey == null || !isMutatingMethod(method)) {
            filterChain.doFilter(request, response);
            return;
        }
        
        // Wrap request and response to read body
        ContentCachingRequestWrapper requestWrapper = new ContentCachingRequestWrapper(request);
        ContentCachingResponseWrapper responseWrapper = new ContentCachingResponseWrapper(response);
        
        try {
            String requestPath = request.getRequestURI();
            String requestPayload = extractPayload(requestWrapper);
            
            // Check for existing idempotency record
            Optional<String> cachedResponse = idempotencyService.checkIdempotency(
                idempotencyKey,
                method,
                requestPath,
                requestPayload
            );
            
            if (cachedResponse.isPresent()) {
                // Return cached response
                log.info("Returning cached response for idempotency key: {}", idempotencyKey);
                writeCachedResponse(response, cachedResponse.get());
                return;
            }
            
            // Process new request
            filterChain.doFilter(requestWrapper, responseWrapper);
            
            // Store idempotency record if successful (2xx status)
            int status = responseWrapper.getStatus();
            if (status >= 200 && status < 300) {
                String responseSnippet = extractResponseSnippet(responseWrapper);
                idempotencyService.storeIdempotency(
                    idempotencyKey,
                    method,
                    requestPath,
                    requestPayload,
                    responseSnippet
                );
            }
            
            // Copy response to original
            responseWrapper.copyBodyToResponse();
            
        } catch (Exception e) {
            log.error("Error processing idempotency for key: {}", idempotencyKey, e);
            // Don't fail the request - let it proceed
            filterChain.doFilter(request, response);
        }
    }
    
    /**
     * Check if HTTP method is mutating (POST, PUT, PATCH, DELETE).
     */
    private boolean isMutatingMethod(String method) {
        return "POST".equalsIgnoreCase(method)
            || "PUT".equalsIgnoreCase(method)
            || "PATCH".equalsIgnoreCase(method)
            || "DELETE".equalsIgnoreCase(method);
    }
    
    /**
     * Extract request payload from cached request wrapper.
     */
    private String extractPayload(ContentCachingRequestWrapper request) {
        byte[] content = request.getContentAsByteArray();
        if (content.length == 0) {
            return "";
        }
        if (content.length > MAX_PAYLOAD_SIZE) {
            log.warn("Request payload exceeds max size for idempotency check");
            return "";
        }
        return new String(content, StandardCharsets.UTF_8);
    }
    
    /**
     * Extract response snippet from cached response wrapper (first 1000 chars).
     */
    private String extractResponseSnippet(ContentCachingResponseWrapper response) {
        byte[] content = response.getContentAsByteArray();
        if (content.length == 0) {
            return "";
        }
        String fullResponse = new String(content, StandardCharsets.UTF_8);
        return fullResponse.length() > 1000 ? fullResponse.substring(0, 1000) : fullResponse;
    }
    
    /**
     * Write cached response directly to servlet response.
     */
    private void writeCachedResponse(HttpServletResponse response, String cachedResponse) throws IOException {
        response.setStatus(HttpStatus.OK.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("X-Idempotency-Replay", "true");
        response.getWriter().write(cachedResponse);
        response.getWriter().flush();
    }
}
