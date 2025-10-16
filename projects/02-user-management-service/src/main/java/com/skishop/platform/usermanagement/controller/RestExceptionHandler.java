package com.skishop.platform.usermanagement.controller;

import com.skishop.platform.usermanagement.application.MissingIdempotencyKeyException;
import com.skishop.platform.usermanagement.application.PreferenceIdempotencyMismatchException;
import com.skishop.platform.usermanagement.application.PreferenceRateLimitExceededException;
import com.skishop.platform.usermanagement.application.ProfileAlreadyExistsException;
import com.skishop.platform.usermanagement.application.ProfileNotFoundException;
import com.skishop.platform.usermanagement.application.ProfileVersionMismatchException;
import com.skishop.platform.usermanagement.application.RoleApprovalNotFoundException;
import com.skishop.platform.usermanagement.application.RoleAssignmentConflictException;
import com.skishop.platform.usermanagement.application.RoleAssignmentNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class RestExceptionHandler {

    private static final URI VALIDATION_TYPE = URI.create("https://skishop.com/problems/validation-error");
    private static final URI CONFLICT_TYPE = URI.create("https://skishop.com/problems/profile-conflict");
    private static final URI NOT_FOUND_TYPE = URI.create("https://skishop.com/problems/profile-not-found");
    private static final URI ROLE_CONFLICT_TYPE = URI.create("https://skishop.com/problems/role-conflict");
    private static final URI ROLE_NOT_FOUND_TYPE = URI.create("https://skishop.com/problems/role-not-found");
    private static final URI PREFERENCE_CONFLICT_TYPE = URI.create("https://skishop.com/problems/preference-conflict");
    private static final URI PRECONDITION_TYPE = URI.create("https://skishop.com/problems/precondition-required");
    private static final URI NOT_IMPLEMENTED_TYPE = URI.create("https://skishop.com/problems/not-implemented");
    private static final URI RATE_LIMIT_TYPE = URI.create("https://skishop.com/problems/rate-limit-exceeded");

    @ExceptionHandler(MissingIdempotencyKeyException.class)
    ProblemDetail handleMissingIdempotency(MissingIdempotencyKeyException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Missing Idempotency Header");
        problem.setType(VALIDATION_TYPE);
        setInstance(problem, request);
        return problem;
    }

    @ExceptionHandler(ProfileAlreadyExistsException.class)
    ProblemDetail handleProfileConflict(ProfileAlreadyExistsException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Profile Already Exists");
        problem.setType(CONFLICT_TYPE);
        setInstance(problem, request);
        problem.setProperty("email", ex.email());
        problem.setProperty("profileId", ex.profileId());
        return problem;
    }

    @ExceptionHandler(ProfileNotFoundException.class)
    ProblemDetail handleProfileNotFound(ProfileNotFoundException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Profile Not Found");
        problem.setType(NOT_FOUND_TYPE);
        setInstance(problem, request);
        problem.setProperty("profileId", ex.profileId());
        return problem;
    }

    @ExceptionHandler(RoleAssignmentNotFoundException.class)
    ProblemDetail handleRoleAssignmentNotFound(RoleAssignmentNotFoundException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Role Assignment Not Found");
        problem.setType(ROLE_NOT_FOUND_TYPE);
        setInstance(problem, request);
        problem.setProperty("profileId", ex.getProfileId());
        problem.setProperty("role", ex.getRole().name());
        return problem;
    }

    @ExceptionHandler(RoleApprovalNotFoundException.class)
    ProblemDetail handleRoleApprovalNotFound(RoleApprovalNotFoundException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Role Approval Not Found");
        problem.setType(ROLE_NOT_FOUND_TYPE);
        setInstance(problem, request);
        problem.setProperty("profileId", ex.getProfileId());
        problem.setProperty("role", ex.getRole().name());
        return problem;
    }

    @ExceptionHandler(ProfileVersionMismatchException.class)
    ProblemDetail handleVersionMismatch(ProfileVersionMismatchException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.PRECONDITION_FAILED, ex.getMessage());
        problem.setTitle("ETag Mismatch");
        problem.setType(PRECONDITION_TYPE);
        setInstance(problem, request);
        problem.setProperty("expected", ex.expected());
        problem.setProperty("actual", ex.actual());
        return problem;
    }

    @ExceptionHandler(RoleAssignmentConflictException.class)
    ProblemDetail handleRoleAssignmentConflict(RoleAssignmentConflictException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Role Assignment Conflict");
        problem.setType(ROLE_CONFLICT_TYPE);
        setInstance(problem, request);
        problem.setProperty("profileId", ex.getProfileId());
        problem.setProperty("role", ex.getRole().name());
        problem.setProperty("reason", ex.getReason());
        return problem;
    }

    @ExceptionHandler(PreferenceRateLimitExceededException.class)
    ProblemDetail handlePreferenceRateLimit(
            PreferenceRateLimitExceededException ex, HttpServletRequest request, HttpServletResponse response) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
        problem.setTitle("Preference Write Rate Limit Exceeded");
        problem.setType(RATE_LIMIT_TYPE);
        setInstance(problem, request);
        problem.setProperty("profileId", ex.getProfileId());
        problem.setProperty("preferenceKey", ex.getKey().name());
        problem.setProperty("source", ex.getSource());
        problem.setProperty("actorId", ex.getActorId());
        if (ex.getRetryAfter() != null) {
            long retryAfterSeconds = Math.max(1, ex.getRetryAfter().toSeconds());
            problem.setProperty("retryAfterSeconds", retryAfterSeconds);
            if (response != null) {
                response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            }
        }
        return problem;
    }

    @ExceptionHandler(PreferenceIdempotencyMismatchException.class)
    ProblemDetail handlePreferenceIdempotencyMismatch(
            PreferenceIdempotencyMismatchException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Preference Conflict");
        problem.setType(PREFERENCE_CONFLICT_TYPE);
        setInstance(problem, request);
        problem.setProperty("profileId", ex.getProfileId());
        problem.setProperty("preferenceKey", ex.getKey().name());
        return problem;
    }

    @ExceptionHandler(MissingIfMatchHeaderException.class)
    ProblemDetail handleMissingIfMatch(MissingIfMatchHeaderException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.PRECONDITION_REQUIRED, ex.getMessage());
        problem.setTitle("Missing If-Match Header");
        problem.setType(PRECONDITION_TYPE);
        setInstance(problem, request);
        return problem;
    }

    @ExceptionHandler(InvalidIfMatchHeaderException.class)
    ProblemDetail handleInvalidIfMatch(InvalidIfMatchHeaderException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Invalid If-Match Header");
        problem.setType(VALIDATION_TYPE);
        setInstance(problem, request);
        return problem;
    }

    @ExceptionHandler(UnknownPreferenceKeyException.class)
    ProblemDetail handleUnknownPreference(UnknownPreferenceKeyException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Unknown Preference Key");
        problem.setType(VALIDATION_TYPE);
        setInstance(problem, request);
        return problem;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
        problem.setTitle("Validation Error");
        problem.setType(VALIDATION_TYPE);
        setInstance(problem, request);
        problem.setProperty("errors", extractFieldErrors(ex.getBindingResult()));
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail handleUnreadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Request body is required and must contain valid JSON.");
        problem.setTitle("Malformed Request");
        problem.setType(VALIDATION_TYPE);
        setInstance(problem, request);
        return problem;
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ProblemDetail handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content-Type must be application/json when a request body is provided.");
        problem.setTitle("Unsupported Media Type");
        problem.setType(VALIDATION_TYPE);
        setInstance(problem, request);
        if (!ex.getSupportedMediaTypes().isEmpty()) {
            problem.setProperty("supportedMediaTypes", ex.getSupportedMediaTypes());
        }
        return problem;
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Constraint violation");
        problem.setTitle("Constraint Violation");
        problem.setType(VALIDATION_TYPE);
        setInstance(problem, request);
        problem.setProperty(
                "violations",
                ex.getConstraintViolations().stream()
                        .map(violation -> Map.of(
                                "property", violation.getPropertyPath().toString(),
                                "message", violation.getMessage()))
                        .toList());
        return problem;
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    ProblemDetail handleUnsupportedOperation(UnsupportedOperationException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_IMPLEMENTED, ex.getMessage());
        problem.setTitle("Operation Not Implemented");
        problem.setType(NOT_IMPLEMENTED_TYPE);
        setInstance(problem, request);
        return problem;
    }

    private static void setInstance(ProblemDetail problem, HttpServletRequest request) {
        if (request != null) {
            problem.setInstance(URI.create(request.getRequestURI()));
        }
    }

    private static Map<String, String> extractFieldErrors(BindingResult bindingResult) {
        Map<String, String> errors = new HashMap<>();
        bindingResult.getFieldErrors().forEach(fieldError -> errors.put(fieldError.getField(), fieldError.getDefaultMessage()));
        return errors;
    }
}
