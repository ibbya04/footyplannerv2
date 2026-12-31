package com.footyplanner.ingest.application;

import com.footyplanner.ingest.domain.IngestQueueRepository;
import com.footyplanner.ingest.domain.IngestQueueSummary;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class IngestStatusService {

    private final IngestRunRepository ingestRunRepository;
    private final IngestQueueRepository ingestQueueRepository;
    private final Clock clock;

    public IngestStatusService(
            IngestRunRepository ingestRunRepository, IngestQueueRepository ingestQueueRepository, Clock clock) {
        this.ingestRunRepository = Objects.requireNonNull(ingestRunRepository, "ingestRunRepository must not be null");
        this.ingestQueueRepository =
                Objects.requireNonNull(ingestQueueRepository, "ingestQueueRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public IngestStatus getStatus() {
        Instant now = Instant.now(clock);
        IngestRun lastRun = ingestRunRepository.findLatestFinished().orElse(null);
        IngestQueueSummary queue = ingestQueueRepository.getSummary(now);
        return new IngestStatus(lastRun, queue);
    }
}
