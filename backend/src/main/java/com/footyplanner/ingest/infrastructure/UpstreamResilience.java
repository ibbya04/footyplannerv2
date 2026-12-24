package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Applies Resilience4j policies programmatically in a fixed nesting order
 * ({@code Retry -> CircuitBreaker -> RateLimiter -> HTTP}) and translates
 * Resilience4j rejection exceptions into {@link UpstreamUnavailableException} (ADR 0011).
 */
@Component
class UpstreamResilience {

    private final RetryRegistry retryRegistry;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RateLimiterRegistry rateLimiterRegistry;

    UpstreamResilience(
            RetryRegistry retryRegistry,
            CircuitBreakerRegistry circuitBreakerRegistry,
            RateLimiterRegistry rateLimiterRegistry) {
        this.retryRegistry = Objects.requireNonNull(retryRegistry, "retryRegistry must not be null");
        this.circuitBreakerRegistry =
                Objects.requireNonNull(circuitBreakerRegistry, "circuitBreakerRegistry must not be null");
        this.rateLimiterRegistry = Objects.requireNonNull(rateLimiterRegistry, "rateLimiterRegistry must not be null");
    }

    <T> T execute(Upstream upstream, Supplier<T> call) {
        Objects.requireNonNull(upstream, "upstream must not be null");
        Objects.requireNonNull(call, "call must not be null");

        String name = upstream.instanceName();
        Retry retry = retryRegistry.retry(name);
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(name);
        RateLimiter rateLimiter = rateLimiterRegistry.rateLimiter(name);

        // Composed innermost -> outermost: Retry(CircuitBreaker(RateLimiter(call)))
        Supplier<T> rateLimited = RateLimiter.decorateSupplier(rateLimiter, call);
        Supplier<T> circuitBroken = CircuitBreaker.decorateSupplier(circuitBreaker, rateLimited);
        Supplier<T> decorated = Retry.decorateSupplier(retry, circuitBroken);

        try {
            return decorated.get();
        } catch (CallNotPermittedException e) {
            throw new UpstreamUnavailableException(
                    name,
                    UpstreamUnavailableException.Reason.CIRCUIT_OPEN,
                    "Circuit breaker is open for upstream '" + name + "'",
                    e);
        } catch (RequestNotPermitted e) {
            throw new UpstreamUnavailableException(
                    name,
                    UpstreamUnavailableException.Reason.RATE_LIMITED,
                    "Rate limit exceeded for upstream '" + name + "'",
                    e);
        }
    }
}
