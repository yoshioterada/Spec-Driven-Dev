package com.skishop.platform.authentication.oauth;

import com.skishop.platform.authentication.config.OAuthClientProperties;
import com.skishop.platform.authentication.identity.provider.AuthProviderProperties;
import com.skishop.platform.authentication.identity.provider.AuthProviderResolver;
import com.skishop.platform.authentication.oauth.factory.DefaultOAuthRequestFactory;
import com.skishop.platform.authentication.oauth.factory.OAuthRequestFactory;
import com.skishop.platform.authentication.support.OAuthProviderException;
import com.skishop.platform.authentication.support.OAuthProviderException.OAuthErrorType;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AzureOAuthTokenClientTest {

    private static final String VALID_VERIFIER = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";
    private static final double BACKOFF_MULTIPLIER = 2.0;
    private static final long MAX_BACKOFF_MILLIS = 1000;
    private static final double JITTER = 0.2;

    @Test
    void shouldExchangeAuthorizationCodeSuccessfully() {
        WebClient webClient = WebClient.builder().exchangeFunction(request -> Mono.just(successResponse())).build();
        AzureOAuthTokenClient client = newClient(webClient, 1);

        OAuthTokenResult result = client.exchangeAuthorizationCode("auth-code", VALID_VERIFIER, "https://app/callback");

        assertThat(result.accessToken()).isEqualTo("access-token");
        assertThat(result.refreshToken()).isEqualTo("refresh-token");
        assertThat(result.tokenType()).isEqualTo("Bearer");
        assertThat(result.scope()).isEqualTo("api://skishop-dev/.default");
    }

    @Test
    void shouldPropagateInvalidGrantAsBusinessException() {
        WebClient webClient = WebClient.builder().exchangeFunction(request -> Mono.just(invalidGrantResponse())).build();
        AzureOAuthTokenClient client = newClient(webClient, 1);

        assertThatThrownBy(() -> client.exchangeAuthorizationCode("auth-code", VALID_VERIFIER, "https://app/callback"))
                .isInstanceOf(OAuthProviderException.class)
                .hasMessageContaining("Authorization grant is invalid or expired")
                .extracting(ex -> ((OAuthProviderException) ex).errorType().errorCode())
                .isEqualTo("identity.auth.invalid_grant");
    }

    @Test
    void shouldRetryOnServerErrorAndEventuallySucceed() {
        AtomicInteger counter = new AtomicInteger();
        ExchangeFunction exchangeFunction = request -> {
            if (counter.incrementAndGet() < 3) {
                return Mono.just(serverErrorResponse());
            }
            return Mono.just(successResponse());
        };
        WebClient webClient = WebClient.builder().exchangeFunction(exchangeFunction).build();
        AzureOAuthTokenClient client = newClient(webClient, 3);

        OAuthTokenResult result = client.exchangeAuthorizationCode("auth-code", VALID_VERIFIER, "https://app/callback");

        assertThat(counter.get()).isEqualTo(3);
        assertThat(result.accessToken()).isEqualTo("access-token");
    }

    @Test
    void shouldFailAfterRetriesExhausted() {
        ExchangeFunction exchangeFunction = request -> Mono.just(serverErrorResponse());
        WebClient webClient = WebClient.builder().exchangeFunction(exchangeFunction).build();
        AzureOAuthTokenClient client = newClient(webClient, 2);

        assertThatThrownBy(() -> client.exchangeAuthorizationCode("auth-code", VALID_VERIFIER, "https://app/callback"))
                .isInstanceOf(OAuthProviderException.class)
                .extracting(ex -> ((OAuthProviderException) ex).errorType().errorCode())
                .isEqualTo("identity.auth.provider_unavailable");
    }

    private AzureOAuthTokenClient newClient(WebClient webClient, int maxAttempts) {
        CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-oauth");
        Retry retry = Retry.of("test-oauth", retryConfig(maxAttempts));
        OAuthClientProperties properties = properties(maxAttempts);
        OAuthRequestFactory requestFactory = new DefaultOAuthRequestFactory(properties, resolver());
        return new AzureOAuthTokenClient(webClient, properties, circuitBreaker, retry, requestFactory);
    }

    private OAuthClientProperties properties(int retryAttempts) {
        return new OAuthClientProperties(
                "00000000-0000-0000-0000-000000000000",
                "11111111-1111-1111-1111-111111111111",
                "secret",
                "api://skishop-dev/.default",
                "https://example.com/token",
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                new OAuthClientProperties.Retry(retryAttempts, Duration.ofMillis(100), Duration.ofSeconds(1), 0.2));
    }

    private AuthProviderResolver resolver() {
        AuthProviderProperties properties = new AuthProviderProperties();
        properties.setProvider("azureEntraID");
        return new AuthProviderResolver(properties);
    }

    private RetryConfig retryConfig(int maxAttempts) {
        IntervalFunction base = IntervalFunction.ofExponentialBackoff(100, BACKOFF_MULTIPLIER);
        IntervalFunction jittered = attempt -> {
            long capped = Math.min(base.apply(attempt), MAX_BACKOFF_MILLIS);
            double jitterFactor = ThreadLocalRandom.current().nextDouble(1 - JITTER, 1 + JITTER);
            return Math.max(0, (long) Math.round(capped * jitterFactor));
        };
        return RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .intervalFunction(jittered)
                .failAfterMaxAttempts(true)
                .retryOnException(retryPredicate()::test)
                .build();
    }

    private Predicate<Throwable> retryPredicate() {
        return throwable -> {
            if (throwable instanceof OAuthProviderException exception) {
                return exception.errorType() == OAuthErrorType.PROVIDER_UNAVAILABLE
                        || exception.errorType() == OAuthErrorType.PROVIDER_ERROR;
            }
            return throwable instanceof WebClientRequestException;
        };
    }

    private ClientResponse successResponse() {
        return ClientResponse.create(HttpStatus.OK)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{" +
                        "\"token_type\":\"Bearer\"," +
                        "\"access_token\":\"access-token\"," +
                        "\"refresh_token\":\"refresh-token\"," +
                        "\"expires_in\":3600," +
                        "\"scope\":\"api://skishop-dev/.default\"," +
                        "\"id_token\":\"id-token\"," +
                        "\"ext_expires_in\":7200" +
                        "}")
                .build();
    }

    private ClientResponse invalidGrantResponse() {
        return ClientResponse.create(HttpStatus.BAD_REQUEST)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{" +
                        "\"error\":\"invalid_grant\"," +
                        "\"error_description\":\"Authorization grant is invalid or expired\"," +
                        "\"correlation_id\":\"corr-123\"" +
                        "}")
                .build();
    }

    private ClientResponse serverErrorResponse() {
        return ClientResponse.create(HttpStatus.INTERNAL_SERVER_ERROR)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{" +
                        "\"error\":\"server_error\"," +
                        "\"error_description\":\"Temporary issue\"," +
                        "\"correlation_id\":\"corr-456\"" +
                        "}")
                .build();
    }
}
