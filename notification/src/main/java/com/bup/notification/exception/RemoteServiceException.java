package com.bup.notification.exception;

import java.time.Duration;

public class RemoteServiceException extends RuntimeException {
    private final boolean retryable;
    private final Duration retryAfter;

    public RemoteServiceException(String code, boolean retryable, Duration retryAfter) {
        super(code);
        this.retryable = retryable;
        this.retryAfter = retryAfter;
    }

    public boolean retryable() {
        return retryable;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
