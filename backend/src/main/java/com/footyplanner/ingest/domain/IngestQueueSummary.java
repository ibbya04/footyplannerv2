package com.footyplanner.ingest.domain;

public record IngestQueueSummary(long total, long due, long errored, long neverFetched) {}
