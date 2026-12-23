package com.footyplanner.ingest.domain;

/**
 * Thrown when downloading or validating a crest image from ESPN fails.
 * {@link #isRetryable()} distinguishes systemic/transient upstream errors (429, 5xx, timeouts)
 * from item-level failures (404, non-image MIME, empty or oversized payload).
 */
public class CrestDownloadException extends RuntimeException {

    private final boolean retryable;

    public CrestDownloadException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public CrestDownloadException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
