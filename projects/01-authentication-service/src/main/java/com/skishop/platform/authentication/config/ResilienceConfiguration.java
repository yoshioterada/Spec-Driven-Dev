package com.skishop.platform.authentication.config;

import java.util.function.Predicate;

import com.skishop.platform.authentication.support.OAuthProviderException;
import com.skishop.platform.authentication.support.OAuthProviderException.OAuthErrorType;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import java.util.concurrent.ThreadLocalRandom;

@Configuration
@EnableConfigurationProperties(ResilienceProperties.class)
public class ResilienceConfiguration {

    public static final String OAUTH_CIRCUIT_BREAKER = "azure-oauth";
    public static final String SERVICE_BUS_CIRCUIT_BREAKER = "service-bus";
    private static final double BACKOFF_MULTIPLIER = 2.0;
    private static final Predicate<Throwable> OAUTH_RETRY_PREDICATE = throwable -> {
        if (throwable instanceof OAuthProviderException exception) {
            return exception.errorType() == OAuthErrorType.PROVIDER_UNAVAILABLE
                    || exception.errorType() == OAuthErrorType.PROVIDER_ERROR;
        }
        return throwable instanceof WebClientRequestException;
    };

    private final ResilienceProperties properties;

    public ResilienceConfiguration(ResilienceProperties properties) {
        this.properties = properties;
    }

    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry() {
        return CircuitBreakerRegistry.ofDefaults();
    }

    @Bean
    public RetryRegistry retryRegistry() {
        return RetryRegistry.ofDefaults();
    }

    @Bean
    public BulkheadRegistry bulkheadRegistry() {
        return BulkheadRegistry.ofDefaults();
    }

    @Bean
    public CircuitBreaker oauthCircuitBreaker(CircuitBreakerRegistry registry) {
        return registry.circuitBreaker(OAUTH_CIRCUIT_BREAKER,
                buildCircuitBreakerConfig(properties.getOauth().getCircuitBreaker()));
    }

    @Bean
    public Retry oauthRetry(RetryRegistry registry) {
        return registry.retry(OAUTH_CIRCUIT_BREAKER,
                buildRetryConfig(properties.getOauth().getRetry(), OAUTH_RETRY_PREDICATE));
    }

    @Bean
    public CircuitBreaker serviceBusCircuitBreaker(CircuitBreakerRegistry registry) {
        return registry.circuitBreaker(SERVICE_BUS_CIRCUIT_BREAKER,
                buildCircuitBreakerConfig(properties.getServiceBus().getCircuitBreaker()));
    }

    @Bean
    public Retry serviceBusRetry(RetryRegistry registry) {
        return registry.retry(SERVICE_BUS_CIRCUIT_BREAKER,
                buildRetryConfig(properties.getServiceBus().getRetry(), null));
    }

    @Bean
    public Bulkhead serviceBusBulkhead(BulkheadRegistry registry) {
        ResilienceProperties.BulkheadProperties bulkheadProps = properties.getServiceBus().getBulkhead();
        BulkheadConfig config = BulkheadConfig.custom()
                .maxConcurrentCalls(bulkheadProps.getMaxConcurrentCalls())
        .maxWaitDuration(bulkheadProps.getMaxWaitDuration())
                .build();
        return registry.bulkhead(SERVICE_BUS_CIRCUIT_BREAKER, config);
    }

    private CircuitBreakerConfig buildCircuitBreakerConfig(ResilienceProperties.CircuitBreakerProperties props) {
        return CircuitBreakerConfig.custom()
                .failureRateThreshold(props.getFailureRateThreshold())
                .slowCallRateThreshold(props.getSlowCallRateThreshold())
                .slowCallDurationThreshold(props.getSlowCallDuration())
                .slidingWindowSize(props.getSlidingWindowSize())
                .minimumNumberOfCalls(props.getMinimumNumberOfCalls())
                .waitDurationInOpenState(props.getWaitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(Math.max(1, props.getMinimumNumberOfCalls() / 2))
                .build();
    }

    private RetryConfig buildRetryConfig(ResilienceProperties.RetryProperties props,
            Predicate<Throwable> retryPredicate) {
    IntervalFunction intervalFunction = IntervalFunction.ofExponentialBackoff(
        props.getWaitDuration().toMillis(), BACKOFF_MULTIPLIER);
    IntervalFunction cappedWithJitter = attempt -> {
        long baseDelay = intervalFunction.apply(attempt);
        long cappedDelay = Math.min(baseDelay, props.getMaxWaitDuration().toMillis());
        if (props.getJitter() <= 0) {
        return cappedDelay;
        }
        double jitterRange = Math.min(props.getJitter(), 0.95f);
        double jitterFactor = ThreadLocalRandom.current()
            .nextDouble(1 - jitterRange, 1 + jitterRange);
        long jittered = (long) Math.max(0, Math.round(cappedDelay * jitterFactor));
        return Math.max(0, jittered);
    };

        RetryConfig.Builder<Object> builder = RetryConfig.custom()
                .maxAttempts(props.getMaxAttempts())
        .intervalFunction(cappedWithJitter)
                .failAfterMaxAttempts(true);

        if (retryPredicate != null) {
            builder.retryOnException(retryPredicate::test);
        }
        return builder.build();
    }

}
