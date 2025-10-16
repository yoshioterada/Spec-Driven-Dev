package com.skishop.platform.authentication.jwks;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.authentication.config.provider.JwksProperties;
import com.skishop.platform.authentication.identity.provider.AuthProviderResolver;
import com.skishop.platform.authentication.identity.provider.AuthProviderType;
import com.skishop.platform.authentication.identity.provider.IdentityProviderMetadata;
import java.io.IOException;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

@Service
public class JwksService {

    private static final Logger log = LoggerFactory.getLogger(JwksService.class);

    private final AuthProviderResolver providerResolver;
    private final IdentityProviderMetadata metadata;
    private final WebClient jwksWebClient;
    private final WebClient metadataWebClient;
    private final ObjectMapper objectMapper;
    private final JwksProperties jwksProperties;
    private final AtomicReference<CachedJwks> cachedJwks = new AtomicReference<>();

    public JwksService(AuthProviderResolver providerResolver,
        IdentityProviderMetadata metadata,
        @Qualifier("jwksWebClient") WebClient jwksWebClient,
        @Qualifier("openidMetadataWebClient") WebClient metadataWebClient,
            ObjectMapper objectMapper,
            JwksProperties jwksProperties) {
        this.providerResolver = Objects.requireNonNull(providerResolver, "providerResolver must not be null");
        this.metadata = Objects.requireNonNull(metadata, "metadata must not be null");
        this.jwksWebClient = Objects.requireNonNull(jwksWebClient, "jwksWebClient must not be null");
        this.metadataWebClient = Objects.requireNonNull(metadataWebClient, "metadataWebClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.jwksProperties = Objects.requireNonNull(jwksProperties, "jwksProperties must not be null");
    }

    public String fetchJwks() {
        CachedJwks cached = cachedJwks.get();
        Instant now = Instant.now();
        if (cached != null && cached.isFresh(now, jwksProperties.cacheTtl())) {
            return cached.payload();
        }

        try {
            String jwksUri = resolveJwksUri();
            String payload = jwksWebClient.get()
                    .uri(jwksUri)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(jwksProperties.readTimeout())
                    .block(jwksProperties.readTimeout());

            cachedJwks.set(new CachedJwks(payload, now));
            log.debug("Updated JWKS cache from {}", jwksUri);
            return payload;
        } catch (Exception ex) {
            if (cached != null && cached.isUsable(now, jwksProperties.staleTtl())) {
                log.warn("Failed to refresh JWKS from provider {}, serving cached payload: {}",
                        providerResolver.activeProvider().canonicalName(), ex.getMessage());
                return cached.payload();
            }
            throw new IdentityProviderUnavailableException(providerResolver.activeProvider(),
                    "Unable to fetch JWKS from upstream identity provider", ex);
        }
    }

    private String resolveJwksUri() throws IOException {
        if (providerResolver.isKeycloak()) {
            return metadata.jwkSetUri();
        }
        JsonNode response = metadataWebClient.get()
                .uri(metadata.openIdConfigurationUri())
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .bodyToMono(String.class)
                .timeout(jwksProperties.readTimeout())
                .map(this::readTree)
                .block(jwksProperties.readTimeout());
        if (response == null || !response.hasNonNull("jwks_uri")) {
            throw new IdentityProviderUnavailableException(AuthProviderType.AZURE_ENTRA_ID,
                    "OpenID configuration missing jwks_uri", null);
        }
        return response.get("jwks_uri").asText();
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (IOException e) {
            throw new IdentityProviderUnavailableException(providerResolver.activeProvider(),
                    "Failed to parse OpenID configuration", e);
        }
    }

    private record CachedJwks(String payload, Instant fetchedAt) {

        boolean isFresh(Instant now, java.time.Duration ttl) {
            return fetchedAt.plus(ttl).isAfter(now);
        }

        boolean isUsable(Instant now, java.time.Duration staleTtl) {
            return fetchedAt.plus(staleTtl).isAfter(now);
        }
    }
}
