package com.footyplanner.ingest.domain;

import java.time.Instant;
import java.util.Objects;

public record IngestQueueItem(
        String competitionSlug,
        String yearMonth,
        Instant nextDueAt,
        Instant lastFetchedAt,
        IngestQueueStatus lastStatus,
        int consecutiveErrors,
        String lastError) {

    public IngestQueueItem {
        Objects.requireNonNull(competitionSlug, "competitionSlug must not be null");
        Objects.requireNonNull(yearMonth, "yearMonth must not be null");
        Objects.requireNonNull(nextDueAt, "nextDueAt must not be null");
    }
}
