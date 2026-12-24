package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.UpstreamClientException;
import java.util.function.Predicate;

/**
 * Selects only retryable upstream failures for Resilience4j retries and circuit-breaker
 * failure recording (ADR 0011). Item-level non-retryable errors (404, 403, malformed JSON,
 * bad crest MIME/size) and local resilience rejections return {@code false}.
 */
public class RetryableUpstreamPredicate implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable throwable) {
        if (throwable instanceof UpstreamClientException ex) {
            return ex.isRetryable();
        }
        if (throwable instanceof CrestDownloadException ex) {
            return ex.isRetryable();
        }
        return false;
    }
}
