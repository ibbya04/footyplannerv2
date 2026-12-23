package com.footyplanner.ingest.domain;

/**
 * Outbound port used by {@code ingest.application} to push fetched scoreboard data
 * into {@code catalog} without coupling to how {@code catalog} is reached (in-process
 * facade today, HTTP or message broker in Phase 4/5).
 */
public interface ScoreboardCatalogPort {

    CatalogSyncResult syncScoreboard(FetchedScoreboard scoreboard);
}
