package com.footyplanner.ingest.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.UpstreamClientException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration;
import io.github.resilience4j.springboot3.circuitbreaker.autoconfigure.CircuitBreakerProperties;
import io.github.resilience4j.springboot3.ratelimiter.autoconfigure.RateLimiterAutoConfiguration;
import io.github.resilience4j.springboot3.retry.autoconfigure.RetryAutoConfiguration;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Verifies that {@code application.yml} binds all three Resilience4j upstream profiles
 * ({@code espn}, {@code photon}, {@code crests}) with {@link RetryableUpstreamPredicate}
 * and non-failing health indicators (ADR 0011).
 */
class ResilienceConfigBindingTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    RetryAutoConfiguration.class,
                    CircuitBreakerAutoConfiguration.class,
                    RateLimiterAutoConfiguration.class))
            .withInitializer(context -> {
                try {
                    List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                            .load("application", new ClassPathResource("application.yml"));
                    sources.forEach(source ->
                            context.getEnvironment().getPropertySources().addLast(source));
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to load application.yml", e);
                }
            });

    @Test
    void bindsAllThreeUpstreamProfilesFromApplicationYml() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();

            RateLimiterRegistry rlRegistry = context.getBean(RateLimiterRegistry.class);
            RetryRegistry retryRegistry = context.getBean(RetryRegistry.class);
            CircuitBreakerRegistry cbRegistry = context.getBean(CircuitBreakerRegistry.class);
            CircuitBreakerProperties cbProperties = context.getBean(CircuitBreakerProperties.class);

            // Rate limits match upstream profiles
            RateLimiter espnRl = rlRegistry.rateLimiter(Upstream.ESPN.instanceName());
            RateLimiter photonRl = rlRegistry.rateLimiter(Upstream.PHOTON.instanceName());
            RateLimiter crestsRl = rlRegistry.rateLimiter(Upstream.CRESTS.instanceName());
            assertThat(espnRl.getRateLimiterConfig().getLimitForPeriod()).isEqualTo(3);
            assertThat(photonRl.getRateLimiterConfig().getLimitForPeriod()).isEqualTo(1);
            assertThat(crestsRl.getRateLimiterConfig().getLimitForPeriod()).isEqualTo(5);

            // All 3 upstreams have retry + circuit breaker predicates wired and non-failing health indicators
            for (Upstream upstream : Upstream.values()) {
                String name = upstream.instanceName();
                Retry retry = retryRegistry.retry(name);
                assertThat(retry.getRetryConfig().getMaxAttempts()).isEqualTo(3);
                assertThat(retry.getRetryConfig()
                                .getExceptionPredicate()
                                .test(new UpstreamClientException("503", true)))
                        .isTrue();
                assertThat(retry.getRetryConfig()
                                .getExceptionPredicate()
                                .test(new CrestDownloadException("404", false)))
                        .isFalse();

                CircuitBreaker cb = cbRegistry.circuitBreaker(name);
                assertThat(cb.getCircuitBreakerConfig()
                                .getRecordExceptionPredicate()
                                .test(new UpstreamClientException("503", true)))
                        .isTrue();
                assertThat(cb.getCircuitBreakerConfig()
                                .getRecordExceptionPredicate()
                                .test(new CrestDownloadException("404", false)))
                        .isFalse();

                assertThat(cbProperties.findCircuitBreakerProperties(name))
                        .isPresent()
                        .get()
                        .satisfies(props -> {
                            assertThat(props.getRegisterHealthIndicator()).isTrue();
                            assertThat(props.getAllowHealthIndicatorToFail()).isFalse();
                        });
            }

            // Photon has tighter window & longer open wait than ESPN
            assertThat(cbRegistry
                            .circuitBreaker(Upstream.PHOTON.instanceName())
                            .getCircuitBreakerConfig()
                            .getSlidingWindowSize())
                    .isEqualTo(6);
            assertThat(cbRegistry
                            .circuitBreaker(Upstream.ESPN.instanceName())
                            .getCircuitBreakerConfig()
                            .getSlidingWindowSize())
                    .isEqualTo(10);
        });
    }
}
