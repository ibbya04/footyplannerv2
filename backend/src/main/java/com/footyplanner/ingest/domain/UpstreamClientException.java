package com.footyplanner.ingest.domain;

public class UpstreamClientException extends RuntimeException {

    private final boolean retryable;

    public UpstreamClientException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public UpstreamClientException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
