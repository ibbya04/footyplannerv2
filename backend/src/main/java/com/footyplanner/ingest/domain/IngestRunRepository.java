package com.footyplanner.ingest.domain;

import java.util.List;
import java.util.Optional;

public interface IngestRunRepository {

    IngestRun start(IngestRunType runType, String target);

    void finish(
            long id,
            IngestRunStatus status,
            int fixturesUpserted,
            int changesDetected,
            int venuesGeocoded,
            int crestsCopied,
            String errorMessage);

    Optional<IngestRun> findById(long id);

    List<IngestRun> findRecent(int limit);

    Optional<IngestRun> findLatestFinished();
}
