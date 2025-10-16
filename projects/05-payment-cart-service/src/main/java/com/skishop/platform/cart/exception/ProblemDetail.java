package com.skishop.platform.cart.exception;

import org.springframework.http.HttpStatus;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Problem+JSON (RFC 7807) error response.
 */
public record ProblemDetail(
        String type,
        String title,
        int status,
        String detail,
        String instance,
        OffsetDateTime timestamp,
        String traceId,
        Map<String, Object> additionalProperties
) {
    public static ProblemDetailBuilder builder() {
        return new ProblemDetailBuilder();
    }

    public static class ProblemDetailBuilder {
        private String type = "about:blank";
        private String title;
        private int status;
        private String detail;
        private String instance;
        private OffsetDateTime timestamp = OffsetDateTime.now();
        private String traceId;
        private Map<String, Object> additionalProperties = Map.of();

        public ProblemDetailBuilder type(String type) {
            this.type = type;
            return this;
        }

        public ProblemDetailBuilder title(String title) {
            this.title = title;
            return this;
        }

        public ProblemDetailBuilder status(HttpStatus status) {
            this.status = status.value();
            this.title = status.getReasonPhrase();
            return this;
        }

        public ProblemDetailBuilder detail(String detail) {
            this.detail = detail;
            return this;
        }

        public ProblemDetailBuilder instance(String instance) {
            this.instance = instance;
            return this;
        }

        public ProblemDetailBuilder traceId(String traceId) {
            this.traceId = traceId;
            return this;
        }

        public ProblemDetailBuilder additionalProperties(Map<String, Object> properties) {
            this.additionalProperties = properties;
            return this;
        }

        public ProblemDetail build() {
            return new ProblemDetail(type, title, status, detail, instance, timestamp, traceId, additionalProperties);
        }
    }
}
