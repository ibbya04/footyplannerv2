package com.footyplanner.ingest.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface IngestQueueRepository {

    void upsert(IngestQueueItem item);

    Optional<IngestQueueItem> findByKey(String competitionSlug, String yearMonth);

    List<IngestQueueItem> findDue(Instant asOf, int limit);
}
