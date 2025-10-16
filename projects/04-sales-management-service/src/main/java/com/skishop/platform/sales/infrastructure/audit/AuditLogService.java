package com.skishop.platform.sales.infrastructure.audit;

import com.skishop.platform.sales.infrastructure.security.HashingService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.ZonedDateTime;

/**
 * Service for capturing audit events.
 * Spec §14, §7 - Admin API audit logging.
 * 
 * Emits Audit.Security.EventLogged for admin operations.
 */
@Service
public class AuditLogService {
    
    private static final Logger auditLog = LoggerFactory.getLogger("AUDIT");
    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);
    
    private final HashingService hashingService;
    
    public AuditLogService(HashingService hashingService) {
        this.hashingService = hashingService;
    }
    
    /**
     * Log admin action with full audit trail.
     * Spec §14 - Capture IP, actor hash, before/after hashes.
     */
    public void logAdminAction(
            String actor,
            String action,
            String resourceType,
            String resourceId,
            String beforeHash,
            String afterHash) {
        
        String actorHash = hashingService.hashUserId(actor);
        String ipAddress = getClientIpAddress();
        String occurredAt = ZonedDateTime.now().toString();
        
        // Structured audit log entry
        auditLog.info("ADMIN_ACTION actor={} action={} resource_type={} resource_id={} " +
                      "before_hash={} after_hash={} ip={} occurred_at={}",
            actorHash, action, resourceType, resourceId,
            beforeHash != null ? beforeHash : "null",
            afterHash != null ? afterHash : "null",
            ipAddress, occurredAt
        );
        
        // TODO: Emit Audit.Security.EventLogged event via outbox
        log.debug("Audit event logged for action: {} by actor: {}", action, actorHash);
    }
    
    /**
     * Log resource access for admin operations.
     */
    public void logResourceAccess(
            String actor,
            String resourceType,
            String resourceId,
            String operation) {
        
        logAdminAction(actor, operation, resourceType, resourceId, null, null);
    }
    
    /**
     * Log resource modification with before/after state.
     */
    public void logResourceModification(
            String actor,
            String resourceType,
            String resourceId,
            String operation,
            String beforeState,
            String afterState) {
        
        String beforeHash = beforeState != null ? hashingService.sha256WithSalt(beforeState) : null;
        String afterHash = afterState != null ? hashingService.sha256WithSalt(afterState) : null;
        
        logAdminAction(actor, operation, resourceType, resourceId, beforeHash, afterHash);
    }
    
    /**
     * Extract client IP address from request.
     */
    private String getClientIpAddress() {
        try {
            ServletRequestAttributes attributes = 
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            
            if (attributes != null) {
                HttpServletRequest request = attributes.getRequest();
                
                // Check X-Forwarded-For header (behind proxy/load balancer)
                String xForwardedFor = request.getHeader("X-Forwarded-For");
                if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
                    return xForwardedFor.split(",")[0].trim();
                }
                
                // Fall back to remote address
                return request.getRemoteAddr();
            }
        } catch (Exception e) {
            log.warn("Failed to extract client IP address", e);
        }
        
        return "unknown";
    }
}
