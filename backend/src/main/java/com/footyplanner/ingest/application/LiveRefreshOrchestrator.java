package com.footyplanner.ingest.application;

import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.ScoreboardCatalogPort;
import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Refreshes a 2-day UTC scoreboard window ({@code yesterday..today}) only for active
 * competitions that currently have live or imminent matches (ADR 0012).
 */
@Service
public class LiveRefreshOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(LiveRefreshOrchestrator.class);

    private final ScoreboardCatalogPort scoreboardCatalogPort;
    private final ScoreboardIngestionService scoreboardIngestionService;
    private final Clock clock;

    public LiveRefreshOrchestrator(
            ScoreboardCatalogPort scoreboardCatalogPort,
            ScoreboardIngestionService scoreboardIngestionService,
            Clock clock) {
        this.scoreboardCatalogPort =
                Objects.requireNonNull(scoreboardCatalogPort, "scoreboardCatalogPort must not be null");
        this.scoreboardIngestionService =
                Objects.requireNonNull(scoreboardIngestionService, "scoreboardIngestionService must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public LiveRefreshTickSummary runLiveRefreshTick() {
        Instant now = clock.instant();
        List<String> liveSlugs = scoreboardCatalogPort.findLiveCompetitionSlugs(now);
        if (liveSlugs.isEmpty()) {
            return new LiveRefreshTickSummary(0, 0, 0, false);
        }

        LocalDate todayUtc = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate yesterdayUtc = todayUtc.minusDays(1);

        int succeeded = 0;
        int failed = 0;
        boolean abortedByUpstream = false;

        for (String slug : liveSlugs) {
            try {
                scoreboardIngestionService.ingestScoreboard(IngestRunType.LIVE_REFRESH, slug, yesterdayUtc, todayUtc);
                succeeded++;
            } catch (UpstreamUnavailableException e) {
                log.warn("Live refresh paused on {} — upstream unavailable ({})", slug, e.getMessage());
                abortedByUpstream = true;
                break;
            } catch (RuntimeException e) {
                log.warn("Live refresh failed for {}: {}", slug, e.getMessage());
                failed++;
            }
        }

        return new LiveRefreshTickSummary(liveSlugs.size(), succeeded, failed, abortedByUpstream);
    }
}
