package com.footyplanner.ingest.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.footyplanner.ingest.domain.CatalogSyncResult;
import com.footyplanner.ingest.domain.FetchedScoreboard;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.ScoreboardCatalogPort;
import com.footyplanner.ingest.domain.ScoreboardClient;
import com.footyplanner.ingest.domain.UpstreamClientException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ScoreboardIngestionServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 3, 1);
    private static final LocalDate TO = LocalDate.of(2026, 3, 7);
    private static final String SLUG = "eng.1";
    private static final String EXPECTED_TARGET = "eng.1:2026-03-01..2026-03-07";

    @Mock
    private ScoreboardClient scoreboardClient;

    @Mock
    private ScoreboardCatalogPort catalogSyncPort;

    @Mock
    private IngestRunRepository ingestRunRepository;

    private ScoreboardIngestionService service;

    @BeforeEach
    void setUp() {
        service = new ScoreboardIngestionService(scoreboardClient, catalogSyncPort, ingestRunRepository);
    }

    @Test
    void happyPathOrchestratesFetchSyncAndRecordsOkRun() {
        IngestRun startedRun = runningRun(42L, IngestRunType.SWEEP, EXPECTED_TARGET);
        FetchedScoreboard fetched = new FetchedScoreboard(SLUG, "https://example.test/epl.png", List.of());
        CatalogSyncResult expectedResult = new CatalogSyncResult(10, 2);

        when(ingestRunRepository.start(IngestRunType.SWEEP, EXPECTED_TARGET)).thenReturn(startedRun);
        when(scoreboardClient.fetchScoreboard(SLUG, FROM, TO)).thenReturn(fetched);
        when(catalogSyncPort.syncScoreboard(fetched)).thenReturn(expectedResult);

        CatalogSyncResult actual = service.ingestScoreboard(IngestRunType.SWEEP, SLUG, FROM, TO);

        assertThat(actual).isEqualTo(expectedResult);
        verify(ingestRunRepository).start(IngestRunType.SWEEP, EXPECTED_TARGET);
        verify(scoreboardClient).fetchScoreboard(SLUG, FROM, TO);
        verify(catalogSyncPort).syncScoreboard(fetched);
        verify(ingestRunRepository).finish(42L, IngestRunStatus.OK, 10, 2, 0, 0, null);
    }

    @Test
    void invalidInputsThrowBeforeTouchingAnyCollaborator() {
        assertThatThrownBy(() -> service.ingestScoreboard(null, SLUG, FROM, TO))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, null, FROM, TO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, "   ", FROM, TO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, SLUG, null, TO))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, SLUG, FROM, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, SLUG, TO, FROM))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(scoreboardClient, catalogSyncPort, ingestRunRepository);
    }

    @Test
    void whenFetchScoreboardFailsRecordsErrorRunSkipsSyncAndRethrows() {
        IngestRun startedRun = runningRun(7L, IngestRunType.LIVE_REFRESH, EXPECTED_TARGET);
        UpstreamClientException upstreamFailure = new UpstreamClientException("ESPN returned 503", true);

        when(ingestRunRepository.start(IngestRunType.LIVE_REFRESH, EXPECTED_TARGET))
                .thenReturn(startedRun);
        when(scoreboardClient.fetchScoreboard(SLUG, FROM, TO)).thenThrow(upstreamFailure);

        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.LIVE_REFRESH, SLUG, FROM, TO))
                .isSameAs(upstreamFailure);

        verifyNoInteractions(catalogSyncPort);
        verify(ingestRunRepository).finish(7L, IngestRunStatus.ERROR, 0, 0, 0, 0, "ESPN returned 503");
    }

    @Test
    void whenSyncScoreboardFailsRecordsErrorRunAndRethrows() {
        IngestRun startedRun = runningRun(8L, IngestRunType.SWEEP, EXPECTED_TARGET);
        FetchedScoreboard fetched = new FetchedScoreboard(SLUG, null, List.of());
        IllegalStateException syncFailure = new IllegalStateException("Catalog write failed");

        when(ingestRunRepository.start(IngestRunType.SWEEP, EXPECTED_TARGET)).thenReturn(startedRun);
        when(scoreboardClient.fetchScoreboard(SLUG, FROM, TO)).thenReturn(fetched);
        when(catalogSyncPort.syncScoreboard(fetched)).thenThrow(syncFailure);

        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, SLUG, FROM, TO))
                .isSameAs(syncFailure);

        verify(ingestRunRepository).finish(8L, IngestRunStatus.ERROR, 0, 0, 0, 0, "Catalog write failed");
    }

    @Test
    void whenExceptionMessageIsNullOrBlankFallsBackToSimpleClassName() {
        IngestRun startedRun = runningRun(9L, IngestRunType.SWEEP, EXPECTED_TARGET);
        when(ingestRunRepository.start(IngestRunType.SWEEP, EXPECTED_TARGET)).thenReturn(startedRun);
        when(scoreboardClient.fetchScoreboard(SLUG, FROM, TO)).thenThrow(new IllegalStateException("   "));

        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, SLUG, FROM, TO))
                .isInstanceOf(IllegalStateException.class);

        verify(ingestRunRepository).finish(9L, IngestRunStatus.ERROR, 0, 0, 0, 0, "IllegalStateException");
    }

    @Test
    void whenExceptionMessageExceedsMaxLengthTruncatesTo500Chars() {
        IngestRun startedRun = runningRun(10L, IngestRunType.SWEEP, EXPECTED_TARGET);
        String longMessage = "x".repeat(650);
        FetchedScoreboard fetched = new FetchedScoreboard(SLUG, null, List.of());

        when(ingestRunRepository.start(IngestRunType.SWEEP, EXPECTED_TARGET)).thenReturn(startedRun);
        when(scoreboardClient.fetchScoreboard(SLUG, FROM, TO)).thenReturn(fetched);
        when(catalogSyncPort.syncScoreboard(any())).thenThrow(new RuntimeException(longMessage));

        assertThatThrownBy(() -> service.ingestScoreboard(IngestRunType.SWEEP, SLUG, FROM, TO))
                .isInstanceOf(RuntimeException.class);

        verify(ingestRunRepository).finish(10L, IngestRunStatus.ERROR, 0, 0, 0, 0, "x".repeat(500));
    }

    private static IngestRun runningRun(long id, IngestRunType runType, String target) {
        return new IngestRun(
                id,
                runType,
                target,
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
