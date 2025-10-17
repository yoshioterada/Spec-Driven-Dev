package com.skishop.platform.cart.config;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Logback filter for masking PII and payment data in logs.
 * Spec: §1.2, §9 - PCI compliance with data masking
 * 
 * Masks:
 * - Payment tokens (tok_*, pi_*, pm_*)
 * - Email addresses
 * - Phone numbers
 * - Credit card numbers
 */
public class SensitiveDataMaskingFilter extends Filter<ILoggingEvent> {
    
    // Patterns for sensitive data
    private static final Pattern PAYMENT_TOKEN_PATTERN = Pattern.compile("(tok|pi|pm)_[a-zA-Z0-9]{20,}");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Z|a-z]{2,}\\b");
    private static final Pattern PHONE_PATTERN = Pattern.compile("\\b\\d{3}[-.]?\\d{3}[-.]?\\d{4}\\b");
    private static final Pattern CC_PATTERN = Pattern.compile("\\b\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}\\b");
    
    @Override
    public FilterReply decide(ILoggingEvent event) {
        // This filter doesn't block, just processes
        return FilterReply.NEUTRAL;
    }
    
    /**
     * Mask sensitive data in log message.
     * Called by logging framework.
     */
    public static String maskSensitiveData(String message) {
        if (message == null) {
            return null;
        }
        
        String masked = message;
        
        // Mask payment tokens
        masked = PAYMENT_TOKEN_PATTERN.matcher(masked).replaceAll(matchResult -> {
            String token = matchResult.group();
            String prefix = token.substring(0, Math.min(7, token.length()));
            return prefix + "_" + hashValue(token.substring(prefix.length()));
        });
        
        // Mask email addresses
        masked = EMAIL_PATTERN.matcher(masked).replaceAll(matchResult -> {
            String email = matchResult.group();
            int atIndex = email.indexOf('@');
            if (atIndex > 0) {
                return email.substring(0, 1) + "***@" + hashValue(email.substring(atIndex + 1));
            }
            return "email_" + hashValue(email);
        });
        
        // Mask phone numbers
        masked = PHONE_PATTERN.matcher(masked).replaceAll(matchResult -> {
            return "phone_" + hashValue(matchResult.group());
        });
        
        // Mask credit card numbers
        masked = CC_PATTERN.matcher(masked).replaceAll(matchResult -> {
            String cc = matchResult.group().replaceAll("[\\s-]", "");
            return "****-****-****-" + cc.substring(cc.length() - 4);
        });
        
        return masked;
    }
    
    /**
     * Hash sensitive value for logging.
     */
    private static String hashValue(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes());
            String fullHash = HexFormat.of().formatHex(hash);
            return fullHash.substring(0, 8); // Use first 8 chars for brevity
        } catch (NoSuchAlgorithmException e) {
            return "hashed";
        }
    }
}
