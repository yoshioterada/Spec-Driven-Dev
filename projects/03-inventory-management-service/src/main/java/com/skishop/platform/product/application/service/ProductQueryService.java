package com.skishop.platform.product.application.service;

import com.skishop.platform.product.application.model.ProductSearchCriteria;
import com.skishop.platform.product.application.model.ProductSearchCriteria.ProductSearchCursor;
import com.skishop.platform.product.application.model.ProductSearchResult;
import com.skishop.platform.product.application.model.ProductSummary;
import com.skishop.platform.product.application.port.in.ProductQueryInboundPort;
import com.skishop.platform.product.domain.model.ProductAggregate;
import com.skishop.platform.product.domain.model.PublishStatus;
import com.skishop.platform.product.infrastructure.persistence.entity.ProductEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true, transactionManager = "productTransactionManager")
public class ProductQueryService implements ProductQueryInboundPort {

    private static final int DEFAULT_LIMIT = 20;

    private final ProductAggregateMapper aggregateMapper;
    private final EntityManager entityManager;

    public ProductQueryService(ProductAggregateMapper aggregateMapper, EntityManager entityManager) {
        this.aggregateMapper = aggregateMapper;
        this.entityManager = entityManager;
    }

    @Override
    public Optional<ProductAggregate> findById(UUID productId) {
        return aggregateMapper.findById(productId);
    }

    @Override
    public ProductSearchResult search(ProductSearchCriteria criteria) {
        int limit = sanitizeLimit(criteria.limit());

        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<ProductEntity> query = cb.createQuery(ProductEntity.class);
        Root<ProductEntity> root = query.from(ProductEntity.class);

        List<Predicate> predicates = buildPredicates(cb, root, criteria);
        List<Order> orders = buildOrdering(cb, root, criteria);

        query.select(root).where(predicates.toArray(Predicate[]::new)).orderBy(orders);

        TypedQuery<ProductEntity> typedQuery = entityManager.createQuery(query);
        typedQuery.setMaxResults(limit + 1);
        List<ProductEntity> entities = typedQuery.getResultList();

        boolean hasNext = entities.size() > limit;
        if (hasNext) {
            entities = entities.subList(0, limit);
        }

    List<ProductSummary> summaries = entities.stream().map(this::toSummary).toList();
    String nextCursor = hasNext ? encodeCursor(entities.get(entities.size() - 1), criteria.sortField()) : null;

        return new ProductSearchResult(summaries, nextCursor, hasNext);
    }

    private List<Predicate> buildPredicates(CriteriaBuilder cb, Root<ProductEntity> root, ProductSearchCriteria criteria) {
        List<Predicate> predicates = new ArrayList<>();
        criteria.brandId().ifPresent(brandId -> predicates.add(cb.equal(root.get("brandId"), brandId)));
        criteria.categoryId().ifPresent(categoryId -> predicates.add(cb.equal(root.get("categoryId"), categoryId)));
        criteria.publishStatus().ifPresent(status -> predicates.add(cb.equal(root.get("publishStatus"), status.name())));
        criteria.active().ifPresent(active -> predicates.add(cb.equal(root.get("active"), active)));
        criteria.priceMin().ifPresent(min -> predicates.add(cb.greaterThanOrEqualTo(root.get("basePrice"), min)));
        criteria.priceMax().ifPresent(max -> predicates.add(cb.lessThanOrEqualTo(root.get("basePrice"), max)));
        criteria.query().map(q -> q.trim().toLowerCase(Locale.ROOT)).filter(q -> !q.isBlank()).ifPresent(search -> {
            String like = "%" + search + "%";
            predicates.add(cb.or(
                    cb.like(cb.lower(root.get("name")), like),
                    cb.like(cb.lower(root.get("sku")), like)));
        });

        // Apply cursor-based pagination predicate
        ProductSearchCriteria.SortDirection direction = Optional.ofNullable(criteria.sortDirection())
                .orElse(ProductSearchCriteria.SortDirection.DESC);
        ProductSearchCriteria.SortField sortField = Optional.ofNullable(criteria.sortField())
                .orElse(ProductSearchCriteria.SortField.CREATED_AT);
        Expression<UUID> idExpression = root.get("id");

        switch (sortField) {
            case NAME -> {
                Expression<String> expression = cb.lower(root.get("name"));
                applyCursor(cb, predicates, expression, idExpression, direction, criteria.cursor(), value -> value == null
                        ? ""
                        : value.toLowerCase(Locale.ROOT));
            }
            case PRICE -> {
                Expression<BigDecimal> expression = root.get("basePrice");
                applyCursor(cb, predicates, expression, idExpression, direction, criteria.cursor(), value -> value == null || value.isBlank()
                        ? BigDecimal.ZERO
                        : new BigDecimal(value));
            }
            case CREATED_AT -> {
                Expression<OffsetDateTime> expression = root.get("createdAt");
                applyCursor(cb, predicates, expression, idExpression, direction, criteria.cursor(), value -> value == null || value.isBlank()
                        ? OffsetDateTime.ofInstant(Instant.EPOCH, ZoneOffset.UTC)
                        : OffsetDateTime.parse(value));
            }
        }

        return predicates;
    }

    private List<Order> buildOrdering(CriteriaBuilder cb, Root<ProductEntity> root, ProductSearchCriteria criteria) {
        ProductSearchCriteria.SortField sortField = Optional.ofNullable(criteria.sortField())
                .orElse(ProductSearchCriteria.SortField.CREATED_AT);
        ProductSearchCriteria.SortDirection direction = Optional.ofNullable(criteria.sortDirection())
                .orElse(ProductSearchCriteria.SortDirection.DESC);
        Expression<UUID> idExpression = root.get("id");

        return switch (sortField) {
            case NAME -> {
                Expression<String> expression = cb.lower(root.get("name"));
                yield direction == ProductSearchCriteria.SortDirection.ASC
                        ? List.of(cb.asc(expression), cb.asc(idExpression))
                        : List.of(cb.desc(expression), cb.desc(idExpression));
            }
            case PRICE -> {
                Expression<BigDecimal> expression = root.get("basePrice");
                yield direction == ProductSearchCriteria.SortDirection.ASC
                        ? List.of(cb.asc(expression), cb.asc(idExpression))
                        : List.of(cb.desc(expression), cb.desc(idExpression));
            }
            case CREATED_AT -> {
                Expression<OffsetDateTime> expression = root.get("createdAt");
                yield direction == ProductSearchCriteria.SortDirection.ASC
                        ? List.of(cb.asc(expression), cb.asc(idExpression))
                        : List.of(cb.desc(expression), cb.desc(idExpression));
            }
        };
    }

    private <T extends Comparable<? super T>> void applyCursor(
            CriteriaBuilder cb,
            List<Predicate> predicates,
            Expression<T> sortExpression,
            Expression<UUID> idExpression,
            ProductSearchCriteria.SortDirection direction,
            Optional<ProductSearchCursor> cursorOptional,
            Function<String, T> converter) {
        if (cursorOptional.isEmpty()) {
            return;
        }
        ProductSearchCursor cursor = cursorOptional.get();
        if (cursor.productId() == null) {
            throw new IllegalArgumentException("Cursor productId is required");
        }
        T sortValue = converter.apply(cursor.sortValue());
        Predicate compare = direction == ProductSearchCriteria.SortDirection.ASC
                ? cb.greaterThan(sortExpression, sortValue)
                : cb.lessThan(sortExpression, sortValue);
        Predicate tieBreaker = cb.and(
                cb.equal(sortExpression, sortValue),
                direction == ProductSearchCriteria.SortDirection.ASC
                        ? cb.greaterThan(idExpression, cursor.productId())
                        : cb.lessThan(idExpression, cursor.productId()));
        predicates.add(cb.or(compare, tieBreaker));
    }

    private int sanitizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, 100);
    }

    private ProductSummary toSummary(ProductEntity entity) {
        PublishStatus status = PublishStatus.from(entity.getPublishStatus());
        return new ProductSummary(
                entity.getId(),
                entity.getSku(),
                entity.getName(),
                status,
                entity.isActive(),
                entity.isFeatured(),
                entity.getBasePrice(),
                entity.getSalePrice(),
                entity.getUpdatedAt());
    }

    private String encodeCursor(ProductEntity entity, ProductSearchCriteria.SortField sortField) {
        ProductSearchCriteria.SortField effectiveSort = Optional.ofNullable(sortField)
                .orElse(ProductSearchCriteria.SortField.CREATED_AT);
        String sortValue = switch (effectiveSort) {
            case NAME -> Optional.ofNullable(entity.getName()).orElse("").toLowerCase(Locale.ROOT);
            case PRICE -> Optional.ofNullable(entity.getBasePrice()).map(BigDecimal::toPlainString).orElse("0");
            case CREATED_AT -> Optional.ofNullable(entity.getCreatedAt())
                    .orElse(OffsetDateTime.ofInstant(Instant.EPOCH, ZoneOffset.UTC))
                    .toString();
        };
        String raw = sortValue + "|" + entity.getId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
