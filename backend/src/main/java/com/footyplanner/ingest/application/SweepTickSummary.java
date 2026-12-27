package com.footyplanner.ingest.application;

public record SweepTickSummary(
        int seeded, int pruned, int processed, int succeeded, int failed, boolean abortedByUpstream) {}
