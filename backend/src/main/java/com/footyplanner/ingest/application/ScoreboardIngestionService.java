package com.footyplanner.ingest.application;

import com.footyplanner.ingest.domain.CatalogSyncResult;
import com.footyplanner.ingest.domain.FetchedScoreboard;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.ScoreboardCatalogPort;
import com.footyplanner.ingest.domain.ScoreboardClient;
import java.time.LocalDate;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Orchestrates fetching a scoreboard from ESPN, syncing it into {@code catalog}, and
 * recording the audit row in {@code ingest.ingest_runs}.
 *
 * <p>Intentionally NOT {@code @Transactional} (ADR 0007): avoids holding a DB connection
 * open across ESPN HTTP I/O, keeps {@code ingest} and {@code catalog} transactions
 * independent, and ensures {@code status = 'error'} audit rows survive downstream rollbacks.
 */
@Service
public class ScoreboardIngestionService {

    private static final int MAX_ERROR_LENGTH = 500;

    private final ScoreboardClient scoreboardClient;
    private final ScoreboardCatalogPort scoreboardCatalogPort;
    private final IngestRunRepository ingestRunRepository;

    public ScoreboardIngestionService(
            ScoreboardClient scoreboardClient,
            ScoreboardCatalogPort scoreboardCatalogPort,
            IngestRunRepository ingestRunRepository) {
        this.scoreboardClient = scoreboardClient;
        this.scoreboardCatalogPort = scoreboardCatalogPort;
        this.ingestRunRepository = ingestRunRepository;
    }

    public CatalogSyncResult ingestScoreboard(
            IngestRunType runType, String competitionSlug, LocalDate from, LocalDate to) {
        Objects.requireNonNull(runType, "runType must not be null");
        if (competitionSlug == null || competitionSlug.isBlank()) {
            throw new IllegalArgumentException("competitionSlug must not be blank");
        }
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from (" + from + ") must not be after to (" + to + ")");
        }

        String target = competitionSlug + ":" + from + ".." + to;
        IngestRun run = ingestRunRepository.start(runType, target);

        try {
            FetchedScoreboard scoreboard = scoreboardClient.fetchScoreboard(competitionSlug, from, to);
            CatalogSyncResult result = scoreboardCatalogPort.syncScoreboard(scoreboard);
            ingestRunRepository.finish(
                    run.id(), IngestRunStatus.OK, result.fixturesUpserted(), result.changesDetected(), 0, 0, null);
            return result;
        } catch (RuntimeException e) {
            ingestRunRepository.finish(run.id(), IngestRunStatus.ERROR, 0, 0, 0, 0, formatError(e));
            throw e;
        }
    }

    private static String formatError(RuntimeException e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            message = e.getClass().getSimpleName();
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
