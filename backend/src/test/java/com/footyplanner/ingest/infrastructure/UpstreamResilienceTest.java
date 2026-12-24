package com.footyplanner.ingest.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.UpstreamClientException;
import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class UpstreamResilienceTest {

    @Test
    void retriesRetryableErrorsWithExponentialBackoffAndSucceeds() {
        RetryRegistry retryRegistry = RetryRegistry.of(RetryConfig.custom()
                .maxAttempts(3)
                .intervalFunction(IntervalFunction.ofExponentialBackoff(Duration.ofMillis(10), 2.0))
                .retryOnException(new RetryableUpstreamPredicate())
                .build());
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(defaultCircuitBreakerConfig(10, 10, 50));
        RateLimiterRegistry rlRegistry = RateLimiterRegistry.of(defaultRateLimiterConfig(100, Duration.ofSeconds(1)));

        List<Duration> waitIntervals = new ArrayList<>();
        Retry retry = retryRegistry.retry(Upstream.ESPN.instanceName());
        retry.getEventPublisher().onRetry(event -> waitIntervals.add(event.getWaitInterval()));

        UpstreamResilience resilience = new UpstreamResilience(retryRegistry, cbRegistry, rlRegistry);
        AtomicInteger attempts = new AtomicInteger();

        String result = resilience.execute(Upstream.ESPN, () -> {
            if (attempts.incrementAndGet() < 3) {
                throw new UpstreamClientException("HTTP 503", true);
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(waitIntervals).hasSize(2);
        assertThat(waitIntervals.get(0)).isEqualTo(Duration.ofMillis(10));
        assertThat(waitIntervals.get(1)).isEqualTo(Duration.ofMillis(20));
    }

    @Test
    void retriesRetryableCrestDownloadException() {
        UpstreamResilience resilience = TestUpstreamResilience.fastRetries(3);
        AtomicInteger attempts = new AtomicInteger();

        String result = resilience.execute(Upstream.CRESTS, () -> {
            if (attempts.incrementAndGet() < 2) {
                throw new CrestDownloadException("HTTP 429", true);
            }
            return "png-bytes";
        });

        assertThat(result).isEqualTo("png-bytes");
        assertThat(attempts.get()).isEqualTo(2);
    }

    @Test
    void doesNotRetryOrTripCircuitBreakerOnNonRetryableErrors() {
        RetryRegistry retryRegistry = RetryRegistry.of(fastRetryConfig(3));
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(defaultCircuitBreakerConfig(4, 4, 50));
        RateLimiterRegistry rlRegistry = RateLimiterRegistry.of(defaultRateLimiterConfig(100, Duration.ofSeconds(1)));

        UpstreamResilience resilience = new UpstreamResilience(retryRegistry, cbRegistry, rlRegistry);
        AtomicInteger attempts = new AtomicInteger();

        for (int i = 0; i < 6; i++) {
            assertThatThrownBy(() -> resilience.execute(Upstream.CRESTS, () -> {
                        attempts.incrementAndGet();
                        throw new CrestDownloadException("HTTP 404", false);
                    }))
                    .isInstanceOf(CrestDownloadException.class)
                    .extracting(e -> ((CrestDownloadException) e).isRetryable())
                    .isEqualTo(false);
        }

        assertThat(attempts.get()).isEqualTo(6);
        CircuitBreaker breaker = cbRegistry.circuitBreaker(Upstream.CRESTS.instanceName());
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void tripsCircuitBreakerOnRetryableFailuresAndTranslatesOpenCircuitToDomainException() {
        RetryRegistry retryRegistry = RetryRegistry.of(fastRetryConfig(3));
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(defaultCircuitBreakerConfig(6, 6, 50));
        RateLimiterRegistry rlRegistry = RateLimiterRegistry.of(defaultRateLimiterConfig(100, Duration.ofSeconds(1)));

        UpstreamResilience resilience = new UpstreamResilience(retryRegistry, cbRegistry, rlRegistry);
        AtomicInteger attempts = new AtomicInteger();

        // 2 logical calls x 3 retry attempts = 6 failed calls -> trips circuit OPEN
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> resilience.execute(Upstream.ESPN, () -> {
                        attempts.incrementAndGet();
                        throw new UpstreamClientException("HTTP 503", true);
                    }))
                    .isInstanceOf(UpstreamClientException.class);
        }

        assertThat(attempts.get()).isEqualTo(6);
        CircuitBreaker breaker = cbRegistry.circuitBreaker(Upstream.ESPN.instanceName());
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // Next call fails fast with UpstreamUnavailableException without invoking supplier
        assertThatThrownBy(() -> resilience.execute(Upstream.ESPN, () -> {
                    attempts.incrementAndGet();
                    return "should-not-run";
                }))
                .isInstanceOf(UpstreamUnavailableException.class)
                .satisfies(ex -> {
                    UpstreamUnavailableException unavailable = (UpstreamUnavailableException) ex;
                    assertThat(unavailable.upstream()).isEqualTo("espn");
                    assertThat(unavailable.reason()).isEqualTo(UpstreamUnavailableException.Reason.CIRCUIT_OPEN);
                });

        assertThat(attempts.get()).isEqualTo(6);
    }

    @Test
    void stopsRetryingImmediatelyWhenCircuitTripsMidRetry() {
        RetryRegistry retryRegistry = RetryRegistry.of(fastRetryConfig(3));
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(defaultCircuitBreakerConfig(2, 2, 50));
        RateLimiterRegistry rlRegistry = RateLimiterRegistry.of(defaultRateLimiterConfig(100, Duration.ofSeconds(1)));

        UpstreamResilience resilience = new UpstreamResilience(retryRegistry, cbRegistry, rlRegistry);
        AtomicInteger attempts = new AtomicInteger();

        // Attempt 1 fails, Attempt 2 fails -> breaker trips OPEN -> Attempt 3 is short-circuited
        assertThatThrownBy(() -> resilience.execute(Upstream.ESPN, () -> {
                    attempts.incrementAndGet();
                    throw new UpstreamClientException("HTTP 503", true);
                }))
                .isInstanceOf(UpstreamUnavailableException.class)
                .satisfies(ex -> assertThat(((UpstreamUnavailableException) ex).reason())
                        .isEqualTo(UpstreamUnavailableException.Reason.CIRCUIT_OPEN));

        assertThat(attempts.get()).isEqualTo(2);
    }

    @Test
    void rateLimiterCapsRetriesAndDoesNotTripCircuitBreaker() {
        RetryRegistry retryRegistry = RetryRegistry.of(fastRetryConfig(4));
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(defaultCircuitBreakerConfig(4, 4, 50));
        RateLimiterRegistry rlRegistry = RateLimiterRegistry.of(RateLimiterConfig.custom()
                .limitForPeriod(2)
                .limitRefreshPeriod(Duration.ofSeconds(10))
                .timeoutDuration(Duration.ofMillis(10))
                .build());

        UpstreamResilience resilience = new UpstreamResilience(retryRegistry, cbRegistry, rlRegistry);
        AtomicInteger attempts = new AtomicInteger();

        // Attempts 1 and 2 use the 2 permits and fail with 503; Attempt 3 hits RequestNotPermitted
        assertThatThrownBy(() -> resilience.execute(Upstream.PHOTON, () -> {
                    attempts.incrementAndGet();
                    throw new UpstreamClientException("HTTP 503", true);
                }))
                .isInstanceOf(UpstreamUnavailableException.class)
                .satisfies(ex -> {
                    UpstreamUnavailableException unavailable = (UpstreamUnavailableException) ex;
                    assertThat(unavailable.upstream()).isEqualTo("photon");
                    assertThat(unavailable.reason()).isEqualTo(UpstreamUnavailableException.Reason.RATE_LIMITED);
                });

        assertThat(attempts.get()).isEqualTo(2);
        CircuitBreaker breaker = cbRegistry.circuitBreaker(Upstream.PHOTON.instanceName());
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(2);
    }

    @Test
    void recoversFromOpenToClosedViaHalfOpenProbe() throws InterruptedException {
        RetryRegistry retryRegistry = RetryRegistry.of(fastRetryConfig(1));
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(2)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMillis(40))
                .permittedNumberOfCallsInHalfOpenState(1)
                .recordException(new RetryableUpstreamPredicate())
                .build());
        RateLimiterRegistry rlRegistry = RateLimiterRegistry.of(defaultRateLimiterConfig(100, Duration.ofSeconds(1)));

        UpstreamResilience resilience = new UpstreamResilience(retryRegistry, cbRegistry, rlRegistry);

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> resilience.execute(Upstream.PHOTON, () -> {
                        throw new UpstreamClientException("HTTP 503", true);
                    }))
                    .isInstanceOf(UpstreamClientException.class);
        }

        CircuitBreaker breaker = cbRegistry.circuitBreaker(Upstream.PHOTON.instanceName());
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        Thread.sleep(60);

        String recovered = resilience.execute(Upstream.PHOTON, () -> "recovered");
        assertThat(recovered).isEqualTo("recovered");
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void isolatesCircuitBreakersAcrossUpstreams() {
        RetryRegistry retryRegistry = RetryRegistry.of(fastRetryConfig(1));
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(defaultCircuitBreakerConfig(2, 2, 50));
        RateLimiterRegistry rlRegistry = RateLimiterRegistry.of(defaultRateLimiterConfig(100, Duration.ofSeconds(1)));

        UpstreamResilience resilience = new UpstreamResilience(retryRegistry, cbRegistry, rlRegistry);

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> resilience.execute(Upstream.ESPN, () -> {
                        throw new UpstreamClientException("HTTP 503", true);
                    }))
                    .isInstanceOf(UpstreamClientException.class);
        }

        assertThat(cbRegistry.circuitBreaker(Upstream.ESPN.instanceName()).getState())
                .isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(resilience.execute(Upstream.PHOTON, () -> "photon-ok")).isEqualTo("photon-ok");
        assertThat(resilience.execute(Upstream.CRESTS, () -> "crests-ok")).isEqualTo("crests-ok");
    }

    private static RetryConfig fastRetryConfig(int maxAttempts) {
        return RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .waitDuration(Duration.ofMillis(5))
                .retryOnException(new RetryableUpstreamPredicate())
                .build();
    }

    private static CircuitBreakerConfig defaultCircuitBreakerConfig(
            int windowSize, int minCalls, float failureRateThreshold) {
        return CircuitBreakerConfig.custom()
                .slidingWindowSize(windowSize)
                .minimumNumberOfCalls(minCalls)
                .failureRateThreshold(failureRateThreshold)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .recordException(new RetryableUpstreamPredicate())
                .build();
    }

    private static RateLimiterConfig defaultRateLimiterConfig(int limitForPeriod, Duration refreshPeriod) {
        return RateLimiterConfig.custom()
                .limitForPeriod(limitForPeriod)
                .limitRefreshPeriod(refreshPeriod)
                .timeoutDuration(Duration.ofSeconds(1))
                .build();
    }
}
