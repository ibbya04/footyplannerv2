package com.footyplanner.ingest.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface IngestQueueRepository {

    void upsert(IngestQueueItem item);

    Optional<IngestQueueItem> findByKey(String competitionSlug, String yearMonth);

    List<IngestQueueItem> findDue(Instant asOf, int limit);

    int seedMissing(List<String> competitionSlugs, List<String> yearMonths, Instant defaultNextDueAt);

    int pruneBefore(String minYearMonth);

    IngestQueueSummary getSummary(Instant asOf);
}
