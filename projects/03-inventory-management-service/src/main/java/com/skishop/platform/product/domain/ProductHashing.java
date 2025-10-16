package com.skishop.platform.product.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Utility methods for hashing product identifiers and payloads. */
public final class ProductHashing {

    private static final String SALT = "inventory-product";

    private ProductHashing() {
        // Utility
    }

    public static String hashValue(String value) {
        if (value == null || value.isBlank()) {
            return "null";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((value + SALT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
