package com.skishop.platform.cart.exception;

import com.skishop.platform.cart.checkout.CheckoutException;
import com.skishop.platform.cart.service.CartNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Global exception handler for REST controllers.
 * Converts exceptions to Problem+JSON (RFC 7807) responses.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Handle cart not found exceptions.
     */
    @ExceptionHandler(CartNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleCartNotFoundException(
            CartNotFoundException ex,
            HttpServletRequest request) {

        String traceId = UUID.randomUUID().toString();
        logger.warn("Cart not found: {} [traceId={}]", ex.getMessage(), traceId);

        ProblemDetail problem = ProblemDetail.builder()
                .type("https://api.skishop.com/problems/cart-not-found")
                .status(HttpStatus.NOT_FOUND)
                .detail(ex.getMessage())
                .instance(request.getRequestURI())
                .traceId(traceId)
                .build();

        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }

    /**
     * Handle checkout exceptions.
     */
    @ExceptionHandler(CheckoutException.class)
    public ResponseEntity<ProblemDetail> handleCheckoutException(
            CheckoutException ex,
            HttpServletRequest request) {

        String traceId = UUID.randomUUID().toString();
        logger.error("Checkout failed: {} [traceId={}]", ex.getMessage(), traceId, ex);

        ProblemDetail problem = ProblemDetail.builder()
                .type("https://api.skishop.com/problems/checkout-failed")
                .status(HttpStatus.BAD_REQUEST)
                .detail(ex.getMessage())
                .instance(request.getRequestURI())
                .traceId(traceId)
                .build();

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    /**
     * Handle illegal state exceptions.
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ProblemDetail> handleIllegalStateException(
            IllegalStateException ex,
            HttpServletRequest request) {

        String traceId = UUID.randomUUID().toString();
        logger.warn("Illegal state: {} [traceId={}]", ex.getMessage(), traceId);

        ProblemDetail problem = ProblemDetail.builder()
                .type("https://api.skishop.com/problems/illegal-state")
                .status(HttpStatus.CONFLICT)
                .detail(ex.getMessage())
                .instance(request.getRequestURI())
                .traceId(traceId)
                .build();

        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    /**
     * Handle validation exceptions.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidationException(
            MethodArgumentNotValidException ex,
            HttpServletRequest request) {

        String traceId = UUID.randomUUID().toString();
        logger.warn("Validation failed [traceId={}]", traceId);

        Map<String, Object> errors = new HashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.put(error.getField(), error.getDefaultMessage());
        }

        ProblemDetail problem = ProblemDetail.builder()
                .type("https://api.skishop.com/problems/validation-failed")
                .status(HttpStatus.BAD_REQUEST)
                .detail("Request validation failed")
                .instance(request.getRequestURI())
                .traceId(traceId)
                .additionalProperties(Map.of("errors", errors))
                .build();

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
    }

    /**
     * Handle all other exceptions.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleGenericException(
            Exception ex,
            HttpServletRequest request) {

        String traceId = UUID.randomUUID().toString();
        logger.error("Unexpected error: {} [traceId={}]", ex.getMessage(), traceId, ex);

        ProblemDetail problem = ProblemDetail.builder()
                .type("https://api.skishop.com/problems/internal-error")
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .detail("An internal error occurred. Please contact support with trace ID: " + traceId)
                .instance(request.getRequestURI())
                .traceId(traceId)
                .build();

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
    }
}
