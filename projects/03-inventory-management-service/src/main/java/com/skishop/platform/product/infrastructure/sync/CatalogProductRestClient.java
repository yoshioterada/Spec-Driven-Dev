package com.skishop.platform.product.infrastructure.sync;

import com.skishop.platform.inventory.config.InventoryCatalogClientProperties;
import com.skishop.platform.product.application.model.CatalogProductPage;
import com.skishop.platform.product.application.model.CatalogProductPayload;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

public class CatalogProductRestClient {

    private static final Logger log = LoggerFactory.getLogger(CatalogProductRestClient.class);

    private final RestClient restClient;
    private final InventoryCatalogClientProperties properties;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final TimeLimiter timeLimiter;
    private final Bulkhead bulkhead;
    private final ScheduledExecutorService scheduler;

    public CatalogProductRestClient(
            RestClient restClient,
            InventoryCatalogClientProperties properties,
            CircuitBreaker circuitBreaker,
            Retry retry,
            TimeLimiter timeLimiter,
            Bulkhead bulkhead,
            ScheduledExecutorService scheduler) {
        this.restClient = restClient;
        this.properties = properties;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
        this.timeLimiter = timeLimiter;
        this.bulkhead = bulkhead;
        this.scheduler = scheduler;
    }

    public CatalogProductPage fetchProductPage(String cursor, int pageSize) {
        try {
            return executeWithResilienceForPage(cursor, pageSize);
        } catch (CallNotPermittedException ex) {
            throw new CatalogProductClientException("Circuit breaker open for catalog product client", ex);
        } catch (BulkheadFullException ex) {
            throw new CatalogProductClientException("Catalog product client bulkhead exhausted", ex);
        } catch (TimeoutException ex) {
            throw new CatalogProductClientException("Catalog product page request timed out", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new CatalogProductClientException("Catalog product page request interrupted", ex);
        } catch (ExecutionException ex) {
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
            if (cause instanceof CatalogProductClientException clientException) {
                throw clientException;
            }
            throw new CatalogProductClientException("Failed to fetch catalog product page", cause);
        }
    }

    public Optional<CatalogProductPayload> fetchProduct(UUID productId) {
        Optional<CatalogProductPayload> resultSupplier;
        try {
            resultSupplier = executeWithResilience(productId);
        } catch (CallNotPermittedException ex) {
            throw new CatalogProductClientException("Circuit breaker open for catalog product client", ex);
        } catch (BulkheadFullException ex) {
            throw new CatalogProductClientException("Catalog product client bulkhead exhausted", ex);
        } catch (TimeoutException ex) {
            throw new CatalogProductClientException("Catalog product request timed out", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new CatalogProductClientException("Catalog product request interrupted", ex);
        } catch (ExecutionException ex) {
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
            if (cause instanceof CatalogProductClientException clientException) {
                throw clientException;
            }
            if (cause instanceof CallNotPermittedException callNotPermittedException) {
                throw new CatalogProductClientException("Circuit breaker open for catalog product client", callNotPermittedException);
            }
            throw new CatalogProductClientException(
                    "Failed to fetch catalog product %s".formatted(productId), cause);
        }
        return resultSupplier;
    }

    private Optional<CatalogProductPayload> executeWithResilience(UUID productId)
            throws ExecutionException, InterruptedException, TimeoutException {
        Supplier<Optional<CatalogProductPayload>> supplier = () -> fetchInternal(productId);
        Supplier<Optional<CatalogProductPayload>> decoratedSupplier = Retry.decorateSupplier(
                retry, CircuitBreaker.decorateSupplier(circuitBreaker, Bulkhead.decorateSupplier(bulkhead, supplier)));

        try {
            return timeLimiter.executeFutureSupplier(
                    () -> CompletableFuture.supplyAsync(decoratedSupplier::get, scheduler));
        } catch (TimeoutException | InterruptedException | ExecutionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ExecutionException(ex);
        }
    }

    private CatalogProductPage executeWithResilienceForPage(String cursor, int pageSize)
            throws ExecutionException, InterruptedException, TimeoutException {
        Supplier<CatalogProductPage> supplier = () -> fetchPageInternal(cursor, pageSize);
        Supplier<CatalogProductPage> decoratedSupplier = Retry.decorateSupplier(
                retry,
                CircuitBreaker.decorateSupplier(circuitBreaker, Bulkhead.decorateSupplier(bulkhead, supplier)));

        try {
            return timeLimiter.executeFutureSupplier(
                    () -> CompletableFuture.supplyAsync(decoratedSupplier::get, scheduler));
        } catch (TimeoutException | InterruptedException | ExecutionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ExecutionException(ex);
        }
    }

    private CatalogProductPage fetchPageInternal(String cursor, int pageSize) {
        try {
            return restClient
                    .get()
                    .uri(uriBuilder -> {
                        var builder = uriBuilder
                                .pathSegment("api", "v1", "catalog", "products")
                                .queryParam("include", properties.include())
                                .queryParam("limit", pageSize);
                        if (cursor != null && !cursor.isBlank()) {
                            builder.queryParam("cursor", cursor);
                        }
                        return builder.build();
                    })
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(CatalogProductPage.class);
        } catch (RestClientResponseException restClientException) {
            throw new CatalogProductClientException(
                    "Catalog product page request failed with status=%s".formatted(restClientException.getStatusCode()),
                    restClientException);
        } catch (Exception ex) {
            throw new CatalogProductClientException("Catalog product page request failed", ex);
        }
    }

    private Optional<CatalogProductPayload> fetchInternal(UUID productId) {
        try {
            CatalogProductPayload payload = restClient
                    .get()
                    .uri(uriBuilder -> uriBuilder
                            .pathSegment("api", "v1", "catalog", "products", productId.toString())
                            .queryParam("include", properties.include())
                            .build())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(CatalogProductPayload.class);
            if (payload == null) {
                log.warn("Catalog product response was empty for productId={}", productId);
                return Optional.empty();
            }
            return Optional.of(payload);
        } catch (RestClientResponseException restClientException) {
            if (restClientException.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                log.debug("Catalog product not found for productId={}", productId);
                return Optional.empty();
            }
            throw new CatalogProductClientException(
                    "Catalog product request failed with status=%s".formatted(restClientException.getStatusCode()),
                    restClientException);
        } catch (Exception ex) {
            throw new CatalogProductClientException("Catalog product request failed", ex);
        }
    }

}
