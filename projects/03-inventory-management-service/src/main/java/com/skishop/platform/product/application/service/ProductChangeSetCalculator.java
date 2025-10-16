package com.skishop.platform.product.application.service;

import com.skishop.platform.product.domain.event.ProductChangeSet;
import com.skishop.platform.product.domain.model.ProductAggregate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

class ProductChangeSetCalculator {

    ProductChangeSet created(ProductAggregate aggregate) {
        List<String> updatedFields = new ArrayList<>();
        updatedFields.add("sku");
        updatedFields.add("name");
        updatedFields.add("description");
        updatedFields.add("shortDescription");
        updatedFields.add("brandId");
        updatedFields.add("categoryId");
        updatedFields.add("publishStatus");
        updatedFields.add("active");
        updatedFields.add("featured");
        updatedFields.add("discontinued");
        updatedFields.add("shadowCopy");
        updatedFields.add("material");
        updatedFields.add("skiType");
        updatedFields.add("difficultyLevel");
        updatedFields.add("length");
        updatedFields.add("width");
        updatedFields.add("weight");
        updatedFields.add("radius");
        updatedFields.add("flex");
        updatedFields.add("basePrice");
        updatedFields.add("salePrice");
        updatedFields.add("costPrice");
        updatedFields.add("catalogVersion");
        updatedFields.add("publishedAt");
        updatedFields.add("discontinuedAt");
        updatedFields.add("salesCount");
        updatedFields.add("viewCount");
        updatedFields.add("ingestedAt");
        updatedFields.add("lastSyncedAt");
        updatedFields.add("createdAt");
        updatedFields.add("updatedAt");

        List<String> collections = new ArrayList<>();
        if (!aggregate.variants().isEmpty()) {
            collections.add("variants");
        }
        if (!aggregate.images().isEmpty()) {
            collections.add("images");
        }
        if (!aggregate.tags().isEmpty()) {
            collections.add("tags");
        }
        if (!aggregate.additionalSpecs().isEmpty()) {
            collections.add("additionalSpecs");
        }
        return new ProductChangeSet(updatedFields, List.of(), collections);
    }

    ProductChangeSet updated(ProductAggregate before, ProductAggregate after) {
        List<String> updatedFields = new ArrayList<>();
        List<String> removedFields = new ArrayList<>();
        Set<String> collections = new HashSet<>();

        compare("name", before.name(), after.name(), updatedFields, removedFields);
        compare("description", before.description(), after.description(), updatedFields, removedFields);
        compare("shortDescription", before.shortDescription(), after.shortDescription(), updatedFields, removedFields);
        compare("sku", before.sku(), after.sku(), updatedFields, removedFields);
        compare("brandId", before.brand().id(), after.brand().id(), updatedFields, removedFields);
        compare("categoryId", before.category().id(), after.category().id(), updatedFields, removedFields);
        compare("publishStatus", before.publishStatus(), after.publishStatus(), updatedFields, removedFields);
        compare("active", before.active(), after.active(), updatedFields, removedFields);
        compare("featured", before.featured(), after.featured(), updatedFields, removedFields);
        compare("discontinued", before.discontinued(), after.discontinued(), updatedFields, removedFields);
        compare("shadowCopy", before.shadowCopy(), after.shadowCopy(), updatedFields, removedFields);
        compare("material", before.material(), after.material(), updatedFields, removedFields);
        compare("skiType", before.skiType(), after.skiType(), updatedFields, removedFields);
        compare("difficultyLevel", before.difficultyLevel(), after.difficultyLevel(), updatedFields, removedFields);
        compare("length", before.length(), after.length(), updatedFields, removedFields);
        compare("width", before.width(), after.width(), updatedFields, removedFields);
        compare("weight", before.weight(), after.weight(), updatedFields, removedFields);
        compare("radius", before.radius(), after.radius(), updatedFields, removedFields);
        compare("flex", before.flex(), after.flex(), updatedFields, removedFields);
        compareBigDecimal("basePrice", before.basePrice(), after.basePrice(), updatedFields);
        compareBigDecimal("salePrice", before.salePrice(), after.salePrice(), updatedFields);
        compareBigDecimal("costPrice", before.costPrice(), after.costPrice(), updatedFields);
        compare("catalogVersion", before.catalogVersion(), after.catalogVersion(), updatedFields, removedFields);
        compare("publishedAt", before.publishedAt(), after.publishedAt(), updatedFields, removedFields);
        compare("discontinuedAt", before.discontinuedAt(), after.discontinuedAt(), updatedFields, removedFields);

        if (!listEquals(before.variants(), after.variants())) {
            collections.add("variants");
        }
        if (!listEquals(before.images(), after.images())) {
            collections.add("images");
        }
        if (!listEquals(before.tags(), after.tags())) {
            collections.add("tags");
        }
        if (!mapEquals(before.additionalSpecs(), after.additionalSpecs())) {
            collections.add("additionalSpecs");
        }

        return new ProductChangeSet(updatedFields, removedFields, List.copyOf(collections));
    }

    ProductChangeSet forCollectionChange(String collectionName) {
        return new ProductChangeSet(List.of(), List.of(), List.of(collectionName));
    }

    private void compare(
            String field,
            Object before,
            Object after,
            List<String> updatedFields,
            List<String> removedFields) {
        if (!Objects.equals(before, after)) {
            if (after == null || (after instanceof String str && str.isBlank())) {
                removedFields.add(field);
            } else {
                updatedFields.add(field);
            }
        }
    }

    private void compareBigDecimal(String field, BigDecimal before, BigDecimal after, List<String> updatedFields) {
        if (!Objects.equals(normalize(before), normalize(after))) {
            updatedFields.add(field);
        }
    }

    private BigDecimal normalize(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.stripTrailingZeros();
    }

    private boolean listEquals(List<?> first, List<?> second) {
        if (first == null && second == null) {
            return true;
        }
        if (first == null || second == null) {
            return false;
        }
        if (first.size() != second.size()) {
            return false;
        }
        return first.equals(second);
    }

    private boolean mapEquals(java.util.Map<String, String> first, java.util.Map<String, String> second) {
        if (first == null && second == null) {
            return true;
        }
        if (first == null || second == null) {
            return false;
        }
        if (first.size() != second.size()) {
            return false;
        }
        for (String key : first.keySet()) {
            String normalizedKey = key == null ? null : key.toLowerCase(Locale.ROOT);
            String firstValue = first.get(key);
            String secondValue = locate(second, normalizedKey);
            if (!Objects.equals(firstValue, secondValue)) {
                return false;
            }
        }
        return true;
    }

    private String locate(java.util.Map<String, String> map, String normalizedKey) {
        for (java.util.Map.Entry<String, String> entry : map.entrySet()) {
            String key = entry.getKey();
            if (key == null && normalizedKey == null) {
                return entry.getValue();
            }
            if (key != null && key.toLowerCase(Locale.ROOT).equals(normalizedKey)) {
                return entry.getValue();
            }
        }
        return null;
    }
}
