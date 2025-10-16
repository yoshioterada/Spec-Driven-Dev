package com.skishop.platform.authentication.oauth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.skishop.platform.authentication.config.OAuthClientProperties;
import com.skishop.platform.authentication.oauth.factory.OAuthRequestFactory;
import com.skishop.platform.authentication.support.OAuthProviderException;
import com.skishop.platform.authentication.support.OAuthProviderException.OAuthErrorType;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.event.CircuitBreakerOnStateTransitionEvent;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.event.RetryOnRetryEvent;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

public class AzureOAuthTokenClient implements AuthorizationCodeExchangeClient {

    private static final Logger log = LoggerFactory.getLogger(AzureOAuthTokenClient.class);

    private final WebClient webClient;
    private final OAuthClientProperties properties;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final OAuthRequestFactory requestFactory;

    public AzureOAuthTokenClient(WebClient webClient, OAuthClientProperties properties, CircuitBreaker circuitBreaker,
            Retry retry, OAuthRequestFactory requestFactory) {
        this.webClient = Objects.requireNonNull(webClient, "webClient must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.circuitBreaker = Objects.requireNonNull(circuitBreaker, "circuitBreaker must not be null");
        this.retry = Objects.requireNonNull(retry, "retry must not be null");
        this.requestFactory = Objects.requireNonNull(requestFactory, "requestFactory must not be null");
        registerResilienceListeners();
    }

    @Override
    public OAuthTokenResult exchangeAuthorizationCode(String code, String codeVerifier, String redirectUri) {
        if (!StringUtils.hasText(code) || !StringUtils.hasText(codeVerifier) || !StringUtils.hasText(redirectUri)) {
            throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                    "Authorization code, code verifier, and redirect URI are required.", null, null);
        }

    MultiValueMap<String, String> form = requestFactory.buildAuthorizationCodeRequest(code, codeVerifier,
        redirectUri);
    return executeRequest(form)
                .doOnError(throwable -> log.warn("OAuth code exchange failed: {}", throwable.getMessage()))
                .map(AzureOAuthTokenResponse::toResult)
                .block(properties.readTimeout().plus(Duration.ofSeconds(1)));
    }

    @Override
    public OAuthTokenResult refreshToken(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                    "Refresh token must be provided for refresh flow.", null, null);
        }

    MultiValueMap<String, String> form = requestFactory.buildRefreshTokenRequest(refreshToken);

    return executeRequest(form)
                .doOnError(throwable -> log.warn("OAuth refresh failed: {}", throwable.getMessage()))
                .map(AzureOAuthTokenResponse::toResult)
                .block(properties.readTimeout().plus(Duration.ofSeconds(1)));
    }

    private Mono<AzureOAuthTokenResponse> executeRequest(MultiValueMap<String, String> form) {
        Mono<AzureOAuthTokenResponse> responseMono = webClient.post()
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .onStatus(HttpStatusCode::is4xxClientError, response ->
                        response.bodyToMono(AzureOAuthErrorResponse.class)
                                .defaultIfEmpty(AzureOAuthErrorResponse.empty())
                                .flatMap(error -> Mono.error(mapClientError(error))))
                .onStatus(HttpStatusCode::is5xxServerError, response ->
                        response.bodyToMono(AzureOAuthErrorResponse.class)
                                .defaultIfEmpty(AzureOAuthErrorResponse.empty())
                                .flatMap(error -> Mono.error(mapServerError(error, response))))
                .bodyToMono(AzureOAuthTokenResponse.class);

        return responseMono.transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .transformDeferred(RetryOperator.of(retry));
    }

    private OAuthProviderException mapClientError(AzureOAuthErrorResponse error) {
        String errorCode = error.error();
        if ("invalid_grant".equalsIgnoreCase(errorCode)) {
            return new OAuthProviderException(OAuthErrorType.INVALID_GRANT, error.errorDescription(),
                    error.correlationId(), null);
        }
        if ("invalid_client".equalsIgnoreCase(errorCode)) {
            return new OAuthProviderException(OAuthErrorType.INVALID_CLIENT, error.errorDescription(),
                    error.correlationId(), null);
        }
        if ("interaction_required".equalsIgnoreCase(errorCode)) {
            return new OAuthProviderException(OAuthErrorType.INTERACTION_REQUIRED, error.errorDescription(),
                    error.correlationId(), null);
        }
        return new OAuthProviderException(OAuthErrorType.PROVIDER_ERROR,
                error.errorDescription() != null ? error.errorDescription() : "Unexpected client error from Azure OAuth",
                error.correlationId(), null);
    }

    private OAuthProviderException mapServerError(AzureOAuthErrorResponse error, ClientResponse response) {
        Duration retryAfter = null;
        String retryAfterHeader = response.headers().asHttpHeaders().getFirst(HttpHeaders.RETRY_AFTER);
        if (retryAfterHeader != null) {
            try {
                retryAfter = Duration.ofSeconds(Long.parseLong(retryAfterHeader.trim()));
            } catch (NumberFormatException ignored) {
                // Ignore HTTP-date values; retryAfter remains null.
            }
        }
        String detail = error.errorDescription() != null ? error.errorDescription()
                : "Azure Entra ID did not respond within the configured timeout.";
        return new OAuthProviderException(OAuthErrorType.PROVIDER_UNAVAILABLE, detail, error.correlationId(), retryAfter);
    }

    private void registerResilienceListeners() {
        retry.getEventPublisher().onRetry(this::onRetryEvent);
        circuitBreaker.getEventPublisher().onStateTransition(this::onCircuitBreakerTransition);
    }

    private void onRetryEvent(RetryOnRetryEvent event) {
        if (log.isWarnEnabled()) {
            log.warn("Retrying Azure OAuth call attempt #{} due to {}", event.getNumberOfRetryAttempts(),
                    event.getLastThrowable() != null ? event.getLastThrowable().toString() : "unknown error");
        }
    }

    private void onCircuitBreakerTransition(CircuitBreakerOnStateTransitionEvent event) {
        switch (event.getStateTransition()) {
            case CLOSED_TO_OPEN -> log.error("OAuth circuit breaker opened; downstream errors likely");
            case OPEN_TO_HALF_OPEN -> log.info("OAuth circuit breaker entering half-open state for probe requests");
            case HALF_OPEN_TO_CLOSED -> log.info("OAuth circuit breaker closed; downstream service recovered");
            default -> {
                // noop
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AzureOAuthTokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("refresh_token") String refreshToken,
            @JsonProperty("expires_in") long expiresIn,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("scope") String scope,
            @JsonProperty("id_token") String idToken,
            @JsonProperty("ext_expires_in") long extExpiresIn) {

        private OAuthTokenResult toResult() {
            return new OAuthTokenResult(accessToken, refreshToken, expiresIn, tokenType, scope, idToken, extExpiresIn);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AzureOAuthErrorResponse(
            @JsonProperty("error") String error,
            @JsonProperty("error_description") String errorDescription,
            @JsonProperty("correlation_id") String correlationId) {

        private static AzureOAuthErrorResponse empty() {
            return new AzureOAuthErrorResponse(null, null, null);
        }
    }
}
