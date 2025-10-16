package com.skishop.platform.product.domain.event;

import java.util.List;

/**
 * Describes the fields and collections that changed during a product mutation. Used to inform downstream
 * reconciliation (e.g., Catalog) and to provide audit context for Inventory emitted events.
 */
public record ProductChangeSet(
        List<String> updatedFields,
        List<String> removedFields,
        List<String> collectionsTouched) {

    public ProductChangeSet {
        updatedFields = updatedFields == null ? List.of() : List.copyOf(updatedFields);
        removedFields = removedFields == null ? List.of() : List.copyOf(removedFields);
        collectionsTouched = collectionsTouched == null ? List.of() : List.copyOf(collectionsTouched);
    }
}
