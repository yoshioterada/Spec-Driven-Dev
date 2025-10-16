package com.skishop.platform.usermanagement.controller;

public class UnknownPreferenceKeyException extends RuntimeException {
    public UnknownPreferenceKeyException(String key, Throwable cause) {
        super("Unknown preference key: " + key, cause);
    }
}
