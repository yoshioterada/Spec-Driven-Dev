package com.skishop.platform.inventory.support;

import com.skishop.platform.inventory.domain.exception.MissingIdempotencyKeyException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class IdempotencyKeyInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyKeyInterceptor.class);
    private static final Set<String> IDEMPOTENT_METHODS =
            Set.of(HttpMethod.POST.name(), HttpMethod.PUT.name(), HttpMethod.PATCH.name(), HttpMethod.DELETE.name());

    @Override
    public boolean preHandle(
            @org.springframework.lang.NonNull HttpServletRequest request,
            @org.springframework.lang.NonNull HttpServletResponse response,
            @org.springframework.lang.NonNull Object handler)
            throws Exception {
        if (!IDEMPOTENT_METHODS.contains(request.getMethod())) {
            return true;
        }

        boolean enforcementRequired = false;
        if (handler instanceof HandlerMethod handlerMethod) {
            enforcementRequired = handlerMethod.hasMethodAnnotation(RequireIdempotency.class)
                    || handlerMethod.getBeanType().isAnnotationPresent(RequireIdempotency.class);
        }

        if (!enforcementRequired) {
            return true;
        }

        String idempotencyKey = request.getHeader("Idempotency-Key");
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            log.debug("Idempotency-Key header missing for {} {}", request.getMethod(), request.getRequestURI());
            throw new MissingIdempotencyKeyException("Idempotency-Key header is required");
        }
        return true;
    }
}
