package com.footyplanner.ingest.domain;

import java.time.Instant;
import java.util.Objects;

public record IngestRun(
        Long id,
        IngestRunType runType,
        String target,
        Instant startedAt,
        Instant finishedAt,
        IngestRunStatus status,
        int fixturesUpserted,
        int changesDetected,
        int venuesGeocoded,
        int crestsCopied,
        String errorMessage) {

    public IngestRun {
        Objects.requireNonNull(runType, "runType must not be null");
        Objects.requireNonNull(status, "status must not be null");
    }
}
