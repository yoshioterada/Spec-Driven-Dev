package com.skishop.platform.usermanagement.controller;

class MissingIfMatchHeaderException extends RuntimeException {

    MissingIfMatchHeaderException() {
        super("If-Match header with a valid ETag is required for this operation.");
    }
}
