package com.footyplanner.ingest.domain;

import java.time.Instant;
import java.util.List;

/**
 * Outbound port used by {@code ingest.application} to sync fetched scoreboard data
 * and query active/live competition targets from {@code catalog} without coupling
 * to how {@code catalog} is reached (in-process facade today, HTTP or broker in Phase 4/5).
 */
public interface ScoreboardCatalogPort {

    CatalogSyncResult syncScoreboard(FetchedScoreboard scoreboard);

    List<String> findActiveCompetitionSlugs();

    List<String> findLiveCompetitionSlugs(Instant asOf);
}
