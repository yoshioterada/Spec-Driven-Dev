package com.skishop.platform.product.domain.exception;

public class ProductConflictException extends RuntimeException {

    private final String field;
    private final String value;

    public ProductConflictException(String field, String value) {
        super("Product conflict on field '%s' with value '%s'".formatted(field, value));
        this.field = field;
        this.value = value;
    }

    public String getField() {
        return field;
    }

    public String getValue() {
        return value;
    }
}
