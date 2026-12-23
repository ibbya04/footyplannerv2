package com.footyplanner.ingest.application;

import com.footyplanner.ingest.domain.CrestCatalogPort;
import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.CrestDownloader;
import com.footyplanner.ingest.domain.CrestStoragePort;
import com.footyplanner.ingest.domain.CrestSyncSummary;
import com.footyplanner.ingest.domain.DownloadedCrest;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.PendingCrest;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Decoupled bounded batch job that downloads team and competition crests from ESPN,
 * uploads them to S3/MinIO, and persists relative {@code crest_key}s in {@code catalog}
 * (ADR 0008, ADR 0009).
 *
 * <p>Intentionally NOT {@code @Transactional} (ADR 0007): avoids holding a DB connection
 * open across HTTP/S3 I/O and ensures {@code ingest_runs} error audit rows survive
 * downstream failures.
 */
@Service
public class CrestSyncService {

    private static final int MAX_ERROR_LENGTH = 500;

    private final CrestCatalogPort crestCatalogPort;
    private final CrestDownloader crestDownloader;
    private final CrestStoragePort crestStoragePort;
    private final IngestRunRepository ingestRunRepository;

    public CrestSyncService(
            CrestCatalogPort crestCatalogPort,
            CrestDownloader crestDownloader,
            CrestStoragePort crestStoragePort,
            IngestRunRepository ingestRunRepository) {
        this.crestCatalogPort = Objects.requireNonNull(crestCatalogPort, "crestCatalogPort must not be null");
        this.crestDownloader = Objects.requireNonNull(crestDownloader, "crestDownloader must not be null");
        this.crestStoragePort = Objects.requireNonNull(crestStoragePort, "crestStoragePort must not be null");
        this.ingestRunRepository = Objects.requireNonNull(ingestRunRepository, "ingestRunRepository must not be null");
    }

    public CrestSyncSummary syncPendingCrests(int batchSize, int maxAttempts) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }

        String target = "batch:" + batchSize + ",maxAttempts:" + maxAttempts;
        IngestRun run = ingestRunRepository.start(IngestRunType.CREST_SYNC, target);

        int attempted = 0;
        int copied = 0;

        try {
            List<PendingCrest> pendingCrests = crestCatalogPort.findPendingCrests(batchSize, maxAttempts);
            if (pendingCrests == null) {
                throw new IllegalStateException("Pending crests list must not be null");
            }

            for (PendingCrest crest : pendingCrests) {
                if (crest == null) {
                    throw new IllegalArgumentException("Pending crest must not be null");
                }

                try {
                    DownloadedCrest downloaded = crestDownloader.download(crest.espnLogoUrl());
                    String key = crest.storageKey(downloaded.extension());
                    crestStoragePort.put(key, downloaded.content(), downloaded.contentType());
                    crestCatalogPort.recordCrestSuccess(crest.targetType(), crest.entityId(), key);
                    copied++;
                } catch (CrestDownloadException e) {
                    if (e.isRetryable()) {
                        throw e;
                    }
                    crestCatalogPort.recordCrestMiss(crest.targetType(), crest.entityId());
                }
                attempted++;
            }

            ingestRunRepository.finish(run.id(), IngestRunStatus.OK, 0, 0, 0, copied, null);
            return new CrestSyncSummary(attempted, copied);
        } catch (RuntimeException e) {
            ingestRunRepository.finish(run.id(), IngestRunStatus.ERROR, 0, 0, 0, copied, formatError(e));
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
