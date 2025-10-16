package com.skishop.platform.product.domain.exception;

import java.util.List;

public class ProductValidationException extends RuntimeException {

    private final List<String> errors;

    public ProductValidationException(List<String> errors) {
        super("Product validation failed");
        this.errors = List.copyOf(errors);
    }

    public List<String> getErrors() {
        return errors;
    }
}
