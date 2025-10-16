package com.skishop.platform.inventory.support;

import com.skishop.platform.inventory.domain.exception.BundleInactiveException;
import com.skishop.platform.inventory.domain.exception.BundleNotFoundException;
import com.skishop.platform.inventory.domain.exception.BundleValidationException;
import com.skishop.platform.inventory.domain.exception.IdempotencyConflictException;
import com.skishop.platform.inventory.domain.exception.InsufficientInventoryException;
import com.skishop.platform.inventory.domain.exception.MissingIdempotencyKeyException;
import com.skishop.platform.inventory.domain.exception.ReservationNotFoundException;
import com.skishop.platform.inventory.domain.exception.ReservationStatusException;
import com.skishop.platform.inventory.domain.exception.StockAdjustmentException;
import com.skishop.platform.inventory.domain.exception.StockNotFoundException;
import com.skishop.platform.product.domain.exception.ProductConflictException;
import com.skishop.platform.product.domain.exception.ProductNotFoundException;
import com.skishop.platform.product.domain.exception.ProductValidationException;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(StockNotFoundException.class)
    public ProblemDetail handleStockNotFound(StockNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
        problem.setTitle("Stock item not found");
        problem.setDetail(ex.getMessage());
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/stock-not-found"));
        return withTraceId(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Validation error");
        problem.setType(URI.create("https://docs.skishop.dev/errors/common/validation"));
        problem.setDetail(ex.getBindingResult().toString());
        return withTraceId(problem);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Constraint violation");
        problem.setType(URI.create("https://docs.skishop.dev/errors/common/validation"));
        problem.setDetail(ex.getMessage());
        return withTraceId(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadable(HttpMessageNotReadableException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Malformed JSON request");
        problem.setType(URI.create("https://docs.skishop.dev/errors/common/malformed"));
        problem.setDetail("Request body is malformed or missing required fields.");
        return withTraceId(problem);
    }

    @ExceptionHandler(MissingIdempotencyKeyException.class)
    public ProblemDetail handleMissingIdempotency(MissingIdempotencyKeyException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Missing Idempotency Key");
        problem.setType(URI.create("https://docs.skishop.dev/errors/common/idempotency-missing"));
        problem.setDetail(ex.getMessage());
        return withTraceId(problem);
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ProblemDetail handleIdempotencyConflict(IdempotencyConflictException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Idempotency conflict");
        problem.setType(URI.create("https://docs.skishop.dev/errors/common/idempotency-conflict"));
        problem.setDetail("The provided Idempotency-Key conflicts with a previous request.");
        problem.setProperty("idempotencyKey", ex.getIdempotencyKey());
        return withTraceId(problem);
    }

    @ExceptionHandler(InsufficientInventoryException.class)
    public ProblemDetail handleInsufficientInventory(InsufficientInventoryException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Insufficient inventory");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/insufficient"));
        problem.setDetail(ex.getMessage());
        problem.setProperty("sku", ex.getSku());
        problem.setProperty("warehouseId", ex.getWarehouseId());
        return withTraceId(problem);
    }

    @ExceptionHandler(ReservationNotFoundException.class)
    public ProblemDetail handleReservationNotFound(ReservationNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
        problem.setTitle("Reservation not found");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/reservation-not-found"));
        problem.setDetail(ex.getMessage());
        problem.setProperty("reservationId", ex.getReservationId());
        return withTraceId(problem);
    }

    @ExceptionHandler(ReservationStatusException.class)
    public ProblemDetail handleReservationStatus(ReservationStatusException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Invalid reservation state");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/reservation-status"));
        problem.setDetail(ex.getMessage());
        problem.setProperty("reservationId", ex.getReservationId());
        problem.setProperty("status", ex.getStatus());
        return withTraceId(problem);
    }

    @ExceptionHandler(StockAdjustmentException.class)
    public ProblemDetail handleStockAdjustment(StockAdjustmentException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Invalid stock adjustment");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/stock-adjustment"));
        problem.setDetail(ex.getMessage());
        problem.setProperty("sku", ex.getSku());
        problem.setProperty("warehouseId", ex.getWarehouseId());
        return withTraceId(problem);
    }

    @ExceptionHandler(BundleNotFoundException.class)
    public ProblemDetail handleBundleNotFound(BundleNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
        problem.setTitle("Bundle not found");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/bundle-not-found"));
        problem.setDetail(ex.getMessage());
        problem.setProperty("bundleSku", ex.getBundleSku());
        return withTraceId(problem);
    }

    @ExceptionHandler(BundleInactiveException.class)
    public ProblemDetail handleBundleInactive(BundleInactiveException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Bundle inactive");
        problem.setType(URI.create("https://docs.skishop.dev/errors/bundle/inactive"));
        problem.setDetail(ex.getMessage());
        problem.setProperty("bundleSku", ex.getBundleSku());
        return withTraceId(problem);
    }

    @ExceptionHandler(BundleValidationException.class)
    public ProblemDetail handleBundleValidation(BundleValidationException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Invalid bundle definition");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/bundle-validation"));
        problem.setDetail(ex.getMessage());
        return withTraceId(problem);
    }

    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleProductNotFound(ProductNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
        problem.setTitle("Product not found");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/product-not-found"));
        problem.setDetail(ex.getMessage());
        return withTraceId(problem);
    }

    @ExceptionHandler(ProductConflictException.class)
    public ProblemDetail handleProductConflict(ProductConflictException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
        problem.setTitle("Product conflict");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/product-conflict"));
        problem.setDetail(ex.getMessage());
        problem.setProperty("field", ex.getField());
        problem.setProperty("value", ex.getValue());
        return withTraceId(problem);
    }

    @ExceptionHandler(ProductValidationException.class)
    public ProblemDetail handleProductValidation(ProductValidationException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Invalid product request");
        problem.setType(URI.create("https://docs.skishop.dev/errors/inventory/product-validation"));
        problem.setDetail(String.join(", ", ex.getErrors()));
        problem.setProperty("errors", ex.getErrors());
        return withTraceId(problem);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Illegal argument");
        problem.setType(URI.create("https://docs.skishop.dev/errors/common/illegal-argument"));
        problem.setDetail(ex.getMessage());
        return withTraceId(problem);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleGeneric(Exception ex) {
        log.error("Unhandled exception", ex);
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        problem.setTitle("Internal server error");
        problem.setType(URI.create("https://docs.skishop.dev/errors/common/internal"));
        problem.setDetail("An unexpected error occurred. Reference logs with traceId for details.");
        return withTraceId(problem);
    }

    private ProblemDetail withTraceId(ProblemDetail problemDetail) {
        String traceId = MDC.get("traceId");
        problemDetail.setProperty("traceId", Optional.ofNullable(traceId).orElse("unknown"));
        return problemDetail;
    }
}
