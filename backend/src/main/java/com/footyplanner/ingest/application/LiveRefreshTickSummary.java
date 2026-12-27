package com.footyplanner.ingest.application;

public record LiveRefreshTickSummary(int targeted, int succeeded, int failed, boolean abortedByUpstream) {}
