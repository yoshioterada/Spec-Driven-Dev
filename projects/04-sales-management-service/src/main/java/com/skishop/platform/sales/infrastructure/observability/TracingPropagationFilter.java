package com.skishop.platform.sales.infrastructure.observability;

import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Filter for trace propagation and MDC integration.
 * Spec §8, Item #13 - Complete observability implementation.
 * 
 * Copies trace headers to MDC for structured logging.
 */
@Component
public class TracingPropagationFilter extends OncePerRequestFilter {
    
    private static final Logger log = LoggerFactory.getLogger(TracingPropagationFilter.class);
    
    private final Tracer tracer;
    
    public TracingPropagationFilter(Tracer tracer) {
        this.tracer = tracer;
    }
    
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        
        try {
            // Extract trace context
            if (tracer != null && tracer.currentSpan() != null) {
                String traceId = tracer.currentSpan().context().traceId();
                String spanId = tracer.currentSpan().context().spanId();
                
                // Add to MDC for structured logging
                MDC.put("traceId", traceId);
                MDC.put("spanId", spanId);
            }
            
            // Extract correlation ID from header
            String correlationId = request.getHeader("x-correlation-id");
            if (correlationId != null) {
                MDC.put("correlationId", correlationId);
            }
            
            // Extract traceparent header (W3C format)
            String traceparent = request.getHeader("traceparent");
            if (traceparent != null) {
                MDC.put("traceparent", traceparent);
            }
            
            // Extract tracestate header
            String tracestate = request.getHeader("tracestate");
            if (tracestate != null) {
                MDC.put("tracestate", tracestate);
            }
            
            filterChain.doFilter(request, response);
            
        } finally {
            // Clean up MDC
            MDC.remove("traceId");
            MDC.remove("spanId");
            MDC.remove("correlationId");
            MDC.remove("traceparent");
            MDC.remove("tracestate");
        }
    }
}
