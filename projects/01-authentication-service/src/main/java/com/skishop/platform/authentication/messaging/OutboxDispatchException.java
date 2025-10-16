package com.skishop.platform.authentication.messaging;

class OutboxDispatchException extends RuntimeException {

    OutboxDispatchException(String message, Throwable cause) {
        super(message, cause);
    }
}
