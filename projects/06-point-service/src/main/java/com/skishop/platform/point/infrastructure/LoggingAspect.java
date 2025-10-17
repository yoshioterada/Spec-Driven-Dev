package com.skishop.platform.point.infrastructure;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;

@Aspect
@Component
public class LoggingAspect {

    private static final Logger logger = LoggerFactory.getLogger(LoggingAspect.class);
    private static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    private static final String CORRELATION_ID_KEY = "correlationId";
    private static final String CUSTOMER_ID_KEY = "customerId";

    @Around("execution(* com.skishop.platform.point.controller..*(..))")
    public Object logRestController(ProceedingJoinPoint joinPoint) throws Throwable {
        String correlationId = getOrGenerateCorrelationId();
        MDC.put(CORRELATION_ID_KEY, correlationId);
        
        try {
            String methodName = joinPoint.getSignature().toShortString();
            logger.info("REST request: {}", methodName);
            
            long startTime = System.currentTimeMillis();
            Object result = joinPoint.proceed();
            long duration = System.currentTimeMillis() - startTime;
            
            logger.info("REST response: {} completed in {}ms", methodName, duration);
            return result;
        } catch (Exception e) {
            logger.error("REST error: {}", joinPoint.getSignature().toShortString(), e);
            throw e;
        } finally {
            MDC.remove(CORRELATION_ID_KEY);
            MDC.remove(CUSTOMER_ID_KEY);
        }
    }

    @Around("execution(* com.skishop.platform.point.application..*(..))")
    public Object logApplicationService(ProceedingJoinPoint joinPoint) throws Throwable {
        String methodName = joinPoint.getSignature().toShortString();
        logger.debug("Application service call: {}", methodName);
        
        try {
            // Extract customerId from method parameters if present
            Object[] args = joinPoint.getArgs();
            if (args.length > 0 && args[0] instanceof String) {
                String potentialCustomerId = (String) args[0];
                if (potentialCustomerId != null && potentialCustomerId.length() == 26) {
                    MDC.put(CUSTOMER_ID_KEY, hashCustomerId(potentialCustomerId));
                }
            }
            
            return joinPoint.proceed();
        } finally {
            MDC.remove(CUSTOMER_ID_KEY);
        }
    }

    private String getOrGenerateCorrelationId() {
        try {
            ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attributes != null) {
                HttpServletRequest request = attributes.getRequest();
                String correlationId = request.getHeader(CORRELATION_ID_HEADER);
                if (correlationId != null && !correlationId.isBlank()) {
                    return correlationId;
                }
            }
        } catch (Exception e) {
            // Ignore if not in request context
        }
        return UUID.randomUUID().toString();
    }

    private String hashCustomerId(String customerId) {
        // Simple hash for PII protection in logs
        return "CUST_" + Integer.toHexString(customerId.hashCode());
    }
}
