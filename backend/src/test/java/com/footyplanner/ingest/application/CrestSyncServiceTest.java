package com.footyplanner.ingest.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.footyplanner.ingest.domain.CrestCatalogPort;
import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.CrestDownloader;
import com.footyplanner.ingest.domain.CrestStorageException;
import com.footyplanner.ingest.domain.CrestStoragePort;
import com.footyplanner.ingest.domain.CrestSyncSummary;
import com.footyplanner.ingest.domain.CrestTargetType;
import com.footyplanner.ingest.domain.DownloadedCrest;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.PendingCrest;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CrestSyncServiceTest {

    private static final String TARGET = "batch:25,maxAttempts:3";

    @Mock
    private CrestCatalogPort crestCatalogPort;

    @Mock
    private CrestDownloader crestDownloader;

    @Mock
    private CrestStoragePort crestStoragePort;

    @Mock
    private IngestRunRepository ingestRunRepository;

    private CrestSyncService service;

    @BeforeEach
    void setUp() {
        service = new CrestSyncService(crestCatalogPort, crestDownloader, crestStoragePort, ingestRunRepository);
    }

    @Test
    void happyPathDownloadsUploadsAndRecordsCompetitionsAndTeams() {
        PendingCrest epl = new PendingCrest(CrestTargetType.COMPETITION, "eng.1", "https://espn.test/epl.png");
        PendingCrest arsenal = new PendingCrest(CrestTargetType.TEAM, "359", "https://espn.test/359.webp");
        DownloadedCrest eplBytes = new DownloadedCrest(new byte[] {1, 2, 3}, "image/png", "png");
        DownloadedCrest arsenalBytes = new DownloadedCrest(new byte[] {4, 5, 6}, "image/webp", "webp");

        when(ingestRunRepository.start(IngestRunType.CREST_SYNC, TARGET)).thenReturn(runningRun(1L));
        when(crestCatalogPort.findPendingCrests(25, 3)).thenReturn(List.of(epl, arsenal));
        when(crestDownloader.download(epl.espnLogoUrl())).thenReturn(eplBytes);
        when(crestDownloader.download(arsenal.espnLogoUrl())).thenReturn(arsenalBytes);

        CrestSyncSummary summary = service.syncPendingCrests(25, 3);

        assertThat(summary).isEqualTo(new CrestSyncSummary(2, 2));
        verify(crestStoragePort).put("competitions/eng.1.png", eplBytes.content(), "image/png");
        verify(crestCatalogPort).recordCrestSuccess(CrestTargetType.COMPETITION, "eng.1", "competitions/eng.1.png");
        verify(crestStoragePort).put("teams/359.webp", arsenalBytes.content(), "image/webp");
        verify(crestCatalogPort).recordCrestSuccess(CrestTargetType.TEAM, "359", "teams/359.webp");
        verify(ingestRunRepository).finish(1L, IngestRunStatus.OK, 0, 0, 0, 2, null);
    }

    @Test
    void emptyBatchRecordsOkRunWithoutCallingDownloaderOrStorage() {
        when(ingestRunRepository.start(IngestRunType.CREST_SYNC, TARGET)).thenReturn(runningRun(2L));
        when(crestCatalogPort.findPendingCrests(25, 3)).thenReturn(List.of());

        CrestSyncSummary summary = service.syncPendingCrests(25, 3);

        assertThat(summary).isEqualTo(new CrestSyncSummary(0, 0));
        verifyNoInteractions(crestDownloader, crestStoragePort);
        verify(ingestRunRepository).finish(2L, IngestRunStatus.OK, 0, 0, 0, 0, null);
    }

    @Test
    void invalidBatchParametersFailFastBeforeTouchingCollaborators() {
        assertThatThrownBy(() -> service.syncPendingCrests(0, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.syncPendingCrests(-5, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.syncPendingCrests(25, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.syncPendingCrests(25, -1)).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(crestCatalogPort, crestDownloader, crestStoragePort, ingestRunRepository);
    }

    @Test
    void nullEntryInPendingCrestsFailsFastBeforeDownloadingAndRecordsErrorRun() {
        when(ingestRunRepository.start(IngestRunType.CREST_SYNC, TARGET)).thenReturn(runningRun(3L));
        when(crestCatalogPort.findPendingCrests(25, 3)).thenReturn(Arrays.asList((PendingCrest) null));

        assertThatThrownBy(() -> service.syncPendingCrests(25, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Pending crest must not be null");

        verifyNoInteractions(crestDownloader, crestStoragePort);
        verify(ingestRunRepository).finish(3L, IngestRunStatus.ERROR, 0, 0, 0, 0, "Pending crest must not be null");
    }

    @Test
    void nonRetryableDownloadErrorRecordsMissSkipsStorageAndContinuesBatch() {
        PendingCrest missing = new PendingCrest(CrestTargetType.TEAM, "999", "https://espn.test/404.png");
        PendingCrest arsenal = new PendingCrest(CrestTargetType.TEAM, "359", "https://espn.test/359.png");
        DownloadedCrest arsenalBytes = new DownloadedCrest(new byte[] {1, 2, 3}, "image/png", "png");

        when(ingestRunRepository.start(IngestRunType.CREST_SYNC, TARGET)).thenReturn(runningRun(4L));
        when(crestCatalogPort.findPendingCrests(25, 3)).thenReturn(List.of(missing, arsenal));
        when(crestDownloader.download(missing.espnLogoUrl())).thenThrow(new CrestDownloadException("HTTP 404", false));
        when(crestDownloader.download(arsenal.espnLogoUrl())).thenReturn(arsenalBytes);

        CrestSyncSummary summary = service.syncPendingCrests(25, 3);

        assertThat(summary).isEqualTo(new CrestSyncSummary(2, 1));
        verify(crestCatalogPort).recordCrestMiss(CrestTargetType.TEAM, "999");
        verify(crestStoragePort).put("teams/359.png", arsenalBytes.content(), "image/png");
        verifyNoMoreInteractions(crestStoragePort);
        verify(crestCatalogPort).recordCrestSuccess(CrestTargetType.TEAM, "359", "teams/359.png");
        verify(ingestRunRepository).finish(4L, IngestRunStatus.OK, 0, 0, 0, 1, null);
    }

    @Test
    void retryableDownloadErrorAbortsBatchWithoutTouchingRemainingItems() {
        PendingCrest first = new PendingCrest(CrestTargetType.TEAM, "359", "https://espn.test/359.png");
        PendingCrest second = new PendingCrest(CrestTargetType.TEAM, "364", "https://espn.test/364.png");
        PendingCrest third = new PendingCrest(CrestTargetType.TEAM, "382", "https://espn.test/382.png");
        DownloadedCrest firstBytes = new DownloadedCrest(new byte[] {1, 2}, "image/png", "png");
        CrestDownloadException outage = new CrestDownloadException("HTTP 503", true);

        when(ingestRunRepository.start(IngestRunType.CREST_SYNC, TARGET)).thenReturn(runningRun(5L));
        when(crestCatalogPort.findPendingCrests(25, 3)).thenReturn(List.of(first, second, third));
        when(crestDownloader.download(first.espnLogoUrl())).thenReturn(firstBytes);
        when(crestDownloader.download(second.espnLogoUrl())).thenThrow(outage);

        assertThatThrownBy(() -> service.syncPendingCrests(25, 3)).isSameAs(outage);

        verify(crestDownloader).download(first.espnLogoUrl());
        verify(crestDownloader).download(second.espnLogoUrl());
        verifyNoMoreInteractions(crestDownloader);
        verify(crestCatalogPort).findPendingCrests(25, 3);
        verify(crestCatalogPort).recordCrestSuccess(CrestTargetType.TEAM, "359", "teams/359.png");
        verifyNoMoreInteractions(crestCatalogPort);
        verify(ingestRunRepository).finish(5L, IngestRunStatus.ERROR, 0, 0, 0, 1, "HTTP 503");
    }

    @Test
    void storageOutageAbortsBatchWithoutBurningAttemptsOnRemainingItems() {
        PendingCrest first = new PendingCrest(CrestTargetType.TEAM, "359", "https://espn.test/359.png");
        PendingCrest second = new PendingCrest(CrestTargetType.TEAM, "364", "https://espn.test/364.png");
        PendingCrest third = new PendingCrest(CrestTargetType.TEAM, "382", "https://espn.test/382.png");
        DownloadedCrest firstBytes = new DownloadedCrest(new byte[] {1, 2}, "image/png", "png");
        DownloadedCrest secondBytes = new DownloadedCrest(new byte[] {3, 4}, "image/png", "png");
        CrestStorageException minioDown = new CrestStorageException("MinIO unreachable", new RuntimeException());

        when(ingestRunRepository.start(IngestRunType.CREST_SYNC, TARGET)).thenReturn(runningRun(6L));
        when(crestCatalogPort.findPendingCrests(25, 3)).thenReturn(List.of(first, second, third));
        when(crestDownloader.download(first.espnLogoUrl())).thenReturn(firstBytes);
        when(crestDownloader.download(second.espnLogoUrl())).thenReturn(secondBytes);
        doNothing().when(crestStoragePort).put("teams/359.png", firstBytes.content(), "image/png");
        doThrow(minioDown).when(crestStoragePort).put("teams/364.png", secondBytes.content(), "image/png");

        assertThatThrownBy(() -> service.syncPendingCrests(25, 3)).isSameAs(minioDown);

        verify(crestDownloader).download(first.espnLogoUrl());
        verify(crestDownloader).download(second.espnLogoUrl());
        verifyNoMoreInteractions(crestDownloader);
        verify(crestCatalogPort).findPendingCrests(25, 3);
        verify(crestCatalogPort).recordCrestSuccess(CrestTargetType.TEAM, "359", "teams/359.png");
        verifyNoMoreInteractions(crestCatalogPort);
        verify(ingestRunRepository).finish(6L, IngestRunStatus.ERROR, 0, 0, 0, 1, "MinIO unreachable");
    }

    private static IngestRun runningRun(long id) {
        return new IngestRun(
                id,
                IngestRunType.CREST_SYNC,
                TARGET,
                Instant.parse("2026-03-01T12:00:00Z"),
                null,
                IngestRunStatus.RUNNING,
                0,
                0,
                0,
                0,
                null);
    }
}
