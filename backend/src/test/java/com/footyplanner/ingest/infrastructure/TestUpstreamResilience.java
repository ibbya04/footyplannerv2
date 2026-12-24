package com.footyplanner.ingest.infrastructure;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import java.time.Duration;

/**
 * Factory for fast, deterministic in-memory {@link UpstreamResilience} instances in unit tests.
 */
final class TestUpstreamResilience {

    private TestUpstreamResilience() {}

    static UpstreamResilience singleAttempt() {
        RetryConfig retryConfig = RetryConfig.custom()
                .maxAttempts(1)
                .retryOnException(new RetryableUpstreamPredicate())
                .build();
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(100)
                .minimumNumberOfCalls(100)
                .recordException(new RetryableUpstreamPredicate())
                .build();
        RateLimiterConfig rlConfig = RateLimiterConfig.custom()
                .limitForPeriod(1000)
                .limitRefreshPeriod(Duration.ofSeconds(1))
                .timeoutDuration(Duration.ofSeconds(1))
                .build();
        return new UpstreamResilience(
                RetryRegistry.of(retryConfig), CircuitBreakerRegistry.of(cbConfig), RateLimiterRegistry.of(rlConfig));
    }

    static UpstreamResilience fastRetries(int maxAttempts) {
        RetryConfig retryConfig = RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .waitDuration(Duration.ofMillis(5))
                .retryOnException(new RetryableUpstreamPredicate())
                .build();
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(100)
                .minimumNumberOfCalls(100)
                .recordException(new RetryableUpstreamPredicate())
                .build();
        RateLimiterConfig rlConfig = RateLimiterConfig.custom()
                .limitForPeriod(1000)
                .limitRefreshPeriod(Duration.ofSeconds(1))
                .timeoutDuration(Duration.ofSeconds(1))
                .build();
        return new UpstreamResilience(
                RetryRegistry.of(retryConfig), CircuitBreakerRegistry.of(cbConfig), RateLimiterRegistry.of(rlConfig));
    }
}
