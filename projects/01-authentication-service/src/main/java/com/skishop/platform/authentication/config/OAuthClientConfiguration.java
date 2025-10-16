package com.skishop.platform.authentication.config;

import com.skishop.platform.authentication.oauth.AzureOAuthTokenClient;
import com.skishop.platform.authentication.oauth.AuthorizationCodeExchangeClient;
import com.skishop.platform.authentication.oauth.factory.DefaultOAuthRequestFactory;
import com.skishop.platform.authentication.oauth.factory.OAuthRequestFactory;
import com.skishop.platform.authentication.identity.provider.AuthProviderResolver;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

@Configuration
public class OAuthClientConfiguration {

    private static final Logger log = LoggerFactory.getLogger(OAuthClientConfiguration.class);

    @Bean
    WebClient azureOAuthWebClient(OAuthClientProperties properties) {
        HttpClient httpClient = HttpClient.create()
                .responseTimeout(properties.readTimeout())
                .option(io.netty.channel.ChannelOption.CONNECT_TIMEOUT_MILLIS,
                        Math.toIntExact(Math.min(Integer.MAX_VALUE, properties.connectTimeout().toMillis())));

        return WebClient.builder()
                .baseUrl(properties.resolvedTokenEndpoint())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_FORM_URLENCODED_VALUE)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .exchangeStrategies(ExchangeStrategies.builder()
                        .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(256 * 1024))
                        .build())
                .filter(logRequestFilter())
                .build();
    }

    @Bean
    OAuthRequestFactory oauthRequestFactory(OAuthClientProperties properties, AuthProviderResolver resolver) {
        return new DefaultOAuthRequestFactory(properties, resolver);
    }

    @Bean
    AuthorizationCodeExchangeClient authorizationCodeExchangeClient(
        @Qualifier("azureOAuthWebClient") WebClient azureOAuthWebClient,
            OAuthClientProperties properties,
            @Qualifier("oauthCircuitBreaker") CircuitBreaker oauthCircuitBreaker,
            @Qualifier("oauthRetry") Retry oauthRetry,
            OAuthRequestFactory oauthRequestFactory) {
        return new AzureOAuthTokenClient(azureOAuthWebClient, properties, oauthCircuitBreaker, oauthRetry,
                oauthRequestFactory);
    }

    private ExchangeFilterFunction logRequestFilter() {
        return ExchangeFilterFunction.ofRequestProcessor(request -> {
            if (log.isDebugEnabled()) {
                log.debug("Calling Azure OAuth endpoint method={} uri={} headers={}", request.method(),
                        request.url(), redactHeaders(request.headers()));
            }
            return reactor.core.publisher.Mono.just(request);
        });
    }

    private String redactHeaders(HttpHeaders headers) {
        HttpHeaders sanitized = new HttpHeaders();
        sanitized.putAll(headers);
        sanitized.remove(HttpHeaders.COOKIE);
        sanitized.remove(HttpHeaders.SET_COOKIE);
        sanitized.computeIfPresent(HttpHeaders.AUTHORIZATION, (key, values) ->
                values.stream()
                        .map(value -> value.length() < 10 ? "<redacted>" : value.substring(0, 6) + "…redacted")
                        .toList());
        return sanitized.toString();
    }
}
