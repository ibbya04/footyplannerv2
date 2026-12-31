package com.footyplanner.ingest.api;

import com.footyplanner.catalog.api.CatalogStatusDto;
import com.footyplanner.ingest.application.IngestStatus;
import com.footyplanner.ingest.domain.IngestQueueSummary;
import com.footyplanner.ingest.domain.IngestRun;
import java.time.Instant;

public record StatusResponse(LastRunResponse lastRun, QueueStatusResponse queue, CatalogStatusResponse catalog) {

    public record LastRunResponse(
            String runType,
            String status,
            Instant startedAt,
            Instant finishedAt,
            int fixturesUpserted,
            int changesDetected,
            int venuesGeocoded,
            int crestsCopied,
            String errorMessage) {}

    public record QueueStatusResponse(long total, long due, long errored, long neverFetched) {}

    public record CatalogStatusResponse(
            long activeCompetitions,
            long fixtures,
            long venuesTotal,
            long venuesGeocoded,
            long teamsTotal,
            long teamsWithCrest) {}

    public static StatusResponse from(IngestStatus ingestStatus, CatalogStatusDto catalogStatus) {
        IngestRun run = ingestStatus.lastRun();
        LastRunResponse lastRunResponse = run == null
                ? null
                : new LastRunResponse(
                        run.runType().dbValue(),
                        run.status().dbValue(),
                        run.startedAt(),
                        run.finishedAt(),
                        run.fixturesUpserted(),
                        run.changesDetected(),
                        run.venuesGeocoded(),
                        run.crestsCopied(),
                        run.errorMessage());

        IngestQueueSummary queue = ingestStatus.queue();
        QueueStatusResponse queueResponse =
                new QueueStatusResponse(queue.total(), queue.due(), queue.errored(), queue.neverFetched());

        CatalogStatusResponse catalogResponse = new CatalogStatusResponse(
                catalogStatus.activeCompetitions(),
                catalogStatus.fixtures(),
                catalogStatus.venuesTotal(),
                catalogStatus.venuesGeocoded(),
                catalogStatus.teamsTotal(),
                catalogStatus.teamsWithCrest());

        return new StatusResponse(lastRunResponse, queueResponse, catalogResponse);
    }
}
