package com.footyplanner.ingest.application;

import com.footyplanner.ingest.domain.IngestQueueSummary;
import com.footyplanner.ingest.domain.IngestRun;
import java.util.Objects;

public record IngestStatus(IngestRun lastRun, IngestQueueSummary queue) {

    public IngestStatus {
        Objects.requireNonNull(queue, "queue must not be null");
    }
}
