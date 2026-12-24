package com.footyplanner.ingest.domain;

import java.util.Objects;

/**
 * Thrown when an external upstream call is rejected before execution by a resilience
 * policy (open circuit breaker or exhausted rate limiter) (ADR 0011).
 */
public class UpstreamUnavailableException extends RuntimeException {

    public enum Reason {
        CIRCUIT_OPEN,
        RATE_LIMITED
    }

    private final String upstream;
    private final Reason reason;

    public UpstreamUnavailableException(String upstream, Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.upstream = Objects.requireNonNull(upstream, "upstream must not be null");
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
    }

    public String upstream() {
        return upstream;
    }

    public Reason reason() {
        return reason;
    }
}
