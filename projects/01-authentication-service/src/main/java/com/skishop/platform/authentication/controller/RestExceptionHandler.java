package com.skishop.platform.authentication.controller;

import com.skishop.platform.authentication.support.MfaOperationException;
import com.skishop.platform.authentication.support.OAuthProviderException;
import com.skishop.platform.authentication.support.OAuthProviderException.OAuthErrorType;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class RestExceptionHandler {

    @ExceptionHandler(OAuthProviderException.class)
    public ProblemDetail handleOAuthProviderException(OAuthProviderException exception) {
        OAuthErrorType errorType = exception.errorType();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorType.httpStatus(),
                Optional.ofNullable(exception.getMessage()).orElse(errorType.defaultTitle()));
        problem.setTitle(errorType.defaultTitle());
        problem.setType(exception.errorTypeUri());

        String traceId = Optional.ofNullable(MDC.get("traceId")).orElseGet(() -> MDC.get("trace_id"));
        problem.setProperty("traceId", traceId);
        problem.setProperty("errorCode", errorType.errorCode());
        exception.providerTraceId().ifPresent(providerTraceId -> problem.setProperty("providerTraceId", providerTraceId));
        exception.retryAfter()
                .map(Duration::getSeconds)
                .filter(seconds -> seconds > 0)
                .ifPresent(seconds -> problem.setProperty("retryAfter", seconds));
        return problem;
    }

    @ExceptionHandler(MfaOperationException.class)
    public ProblemDetail handleMfaOperationException(MfaOperationException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                exception.errorCode().status(),
                Optional.ofNullable(exception.getMessage()).orElse(exception.errorCode().defaultTitle()));
        problem.setTitle(exception.errorCode().defaultTitle());
        problem.setProperty("errorCode", exception.errorCode().name());
        Optional.ofNullable(MDC.get("traceId")).ifPresent(traceId -> problem.setProperty("traceId", traceId));
        exception.attributes().ifPresent(attributes -> attributes.forEach(problem::setProperty));
        return problem;
    }
}
