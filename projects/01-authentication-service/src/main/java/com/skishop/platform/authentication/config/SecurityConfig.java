package com.skishop.platform.authentication.config;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

import com.skishop.platform.authentication.identity.provider.IdentityProviderMetadata;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtAuthenticationConverter)
            throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(authorize -> authorize
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers(HttpMethod.GET, "/.well-known/jwks.json").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/sessions").permitAll()
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                .anyRequest().authenticated()
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
            );

        return http.build();
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter grantedAuthoritiesConverter = new JwtGrantedAuthoritiesConverter();
        grantedAuthoritiesConverter.setAuthorityPrefix("SCOPE_");
        grantedAuthoritiesConverter.setAuthoritiesClaimName("scope");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(grantedAuthoritiesConverter);
        return converter;
    }

    @Bean
    @ConditionalOnProperty(name = "auth.security.jwt.mock-mode", havingValue = "true")
    JwtDecoder mockedJwtDecoder() {
        return token -> Jwt.withTokenValue(token)
            .header("alg", "none")
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plus(Duration.ofMinutes(5)))
            .claim("sub", "mock-user")
            .build();
    }

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    @ConditionalOnProperty(name = "auth.security.jwt.mock-mode", havingValue = "false", matchIfMissing = true)
    JwtDecoder jwtDecoder(
        IdentityProviderMetadata metadata,
        Optional<String> audience,
        @Value("${auth.security.jwt.clock-skew-seconds:60}") long clockSkewSeconds) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(metadata.jwkSetUri()).build();

        JwtTimestampValidator withCustomClockSkew = new JwtTimestampValidator(Duration.ofSeconds(clockSkewSeconds));
        OAuth2TokenValidator<Jwt> withIssuer = new JwtIssuerValidator(metadata.issuerUri());
        OAuth2TokenValidator<Jwt> withAudience = audience
            .filter(aud -> !aud.isBlank())
            .map(requiredAudience -> (OAuth2TokenValidator<Jwt>) jwt -> {
                if (jwt.getAudience().contains(requiredAudience)) {
                    return OAuth2TokenValidatorResult.success();
                }
                OAuth2Error error = new OAuth2Error(
                        "invalid_token",
                        "The required audience is missing from the token.",
                        "https://datatracker.ietf.org/doc/html/rfc9068");
                return OAuth2TokenValidatorResult.failure(error);
            })
            .orElse(jwt -> OAuth2TokenValidatorResult.success());
        OAuth2TokenValidator<Jwt> defaultValidator = JwtValidators.createDefault();
        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
            withCustomClockSkew,
            withIssuer,
            withAudience,
            defaultValidator
        );
        decoder.setJwtValidator(validator);
        return decoder;
    }
}
