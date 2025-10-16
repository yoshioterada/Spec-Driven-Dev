package com.skishop.platform.usermanagement.controller;

class InvalidIfMatchHeaderException extends RuntimeException {

    InvalidIfMatchHeaderException(String value) {
        super("If-Match header must contain a numerical ETag value. Received: " + value);
    }
}
