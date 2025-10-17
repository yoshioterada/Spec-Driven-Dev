package com.skishop.platform.cart.config;

import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Servlet filter for capturing and propagating trace and correlation IDs.
 * Extracts headers from incoming requests and makes them available throughout the request lifecycle.
 * Spec: §1.2 - Observability, §10 - Tracing compliance
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TracingFilter extends OncePerRequestFilter {
    
    private static final Logger log = LoggerFactory.getLogger(TracingFilter.class);
    
    private static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    private static final String TRACE_PARENT_HEADER = "traceparent";
    private static final String TRACE_ID_MDC_KEY = "traceId";
    private static final String CORRELATION_ID_MDC_KEY = "correlationId";
    
    private final Tracer tracer;
    
    public TracingFilter(Tracer tracer) {
        this.tracer = tracer;
    }
    
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        
        try {
            // Extract or generate correlation ID
            String correlationId = extractCorrelationId(request);
            
            // Extract trace ID from OpenTelemetry context or traceparent header
            String traceId = extractTraceId(request);
            
            // Store in MDC for logging
            MDC.put(CORRELATION_ID_MDC_KEY, correlationId);
            if (traceId != null) {
                MDC.put(TRACE_ID_MDC_KEY, traceId);
            }
            
            // Add to response headers for client tracking
            response.setHeader(CORRELATION_ID_HEADER, correlationId);
            if (traceId != null) {
                response.setHeader("X-Trace-Id", traceId);
            }
            
            // Store correlation ID in request attribute for service layer access
            request.setAttribute(CORRELATION_ID_MDC_KEY, correlationId);
            
            filterChain.doFilter(request, response);
            
        } finally {
            // Clean up MDC
            MDC.remove(CORRELATION_ID_MDC_KEY);
            MDC.remove(TRACE_ID_MDC_KEY);
        }
    }
    
    /**
     * Extract or generate correlation ID from request headers.
     */
    private String extractCorrelationId(HttpServletRequest request) {
        String correlationId = request.getHeader(CORRELATION_ID_HEADER);
        if (correlationId == null || correlationId.trim().isEmpty()) {
            correlationId = UUID.randomUUID().toString();
            log.debug("Generated new correlation ID: {}", correlationId);
        }
        return correlationId;
    }
    
    /**
     * Extract trace ID from OpenTelemetry current span or traceparent header.
     * Follows W3C Trace Context specification.
     */
    private String extractTraceId(HttpServletRequest request) {
        // Try to get from current tracing span (OpenTelemetry)
        if (tracer != null && tracer.currentSpan() != null) {
            String traceId = tracer.currentSpan().context().traceId();
            if (traceId != null && !traceId.isEmpty()) {
                return traceId;
            }
        }
        
        // Fallback: Parse from traceparent header (W3C format: version-traceId-spanId-flags)
        String traceparent = request.getHeader(TRACE_PARENT_HEADER);
        if (traceparent != null && !traceparent.isEmpty()) {
            String[] parts = traceparent.split("-");
            if (parts.length >= 2) {
                return parts[1]; // traceId is the second component
            }
        }
        
        return null;
    }
}
