package com.footyplanner.ingest.application;

import java.time.Duration;
import java.util.Objects;

/**
 * Tuning parameters for a single sweep tick (ADR 0012).
 */
public record SweepPolicy(
        int batchSize,
        int monthsAhead,
        Duration currentMonthRefresh,
        Duration nextMonthRefresh,
        Duration futureMonthRefresh,
        Duration errorBackoffBase,
        Duration errorBackoffMax) {

    public SweepPolicy {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        if (monthsAhead < 0) {
            throw new IllegalArgumentException("monthsAhead must be non-negative");
        }
        Objects.requireNonNull(currentMonthRefresh, "currentMonthRefresh must not be null");
        Objects.requireNonNull(nextMonthRefresh, "nextMonthRefresh must not be null");
        Objects.requireNonNull(futureMonthRefresh, "futureMonthRefresh must not be null");
        Objects.requireNonNull(errorBackoffBase, "errorBackoffBase must not be null");
        Objects.requireNonNull(errorBackoffMax, "errorBackoffMax must not be null");
        if (currentMonthRefresh.isNegative() || currentMonthRefresh.isZero()) {
            throw new IllegalArgumentException("currentMonthRefresh must be positive");
        }
        if (nextMonthRefresh.isNegative() || nextMonthRefresh.isZero()) {
            throw new IllegalArgumentException("nextMonthRefresh must be positive");
        }
        if (futureMonthRefresh.isNegative() || futureMonthRefresh.isZero()) {
            throw new IllegalArgumentException("futureMonthRefresh must be positive");
        }
        if (errorBackoffBase.isNegative() || errorBackoffBase.isZero()) {
            throw new IllegalArgumentException("errorBackoffBase must be positive");
        }
        if (errorBackoffMax.compareTo(errorBackoffBase) < 0) {
            throw new IllegalArgumentException("errorBackoffMax must not be less than errorBackoffBase");
        }
    }
}
