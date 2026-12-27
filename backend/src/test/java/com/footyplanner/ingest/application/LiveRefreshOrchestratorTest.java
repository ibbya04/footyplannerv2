package com.footyplanner.ingest.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.footyplanner.ingest.domain.CatalogSyncResult;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.ScoreboardCatalogPort;
import com.footyplanner.ingest.domain.UpstreamClientException;
import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LiveRefreshOrchestratorTest {

    // 00:05 UTC to explicitly verify the 2-day UTC midnight rollover window
    private static final Instant JUST_AFTER_MIDNIGHT = Instant.parse("2026-12-26T00:05:00Z");

    private ScoreboardCatalogPort catalogPort;
    private ScoreboardIngestionService ingestionService;
    private LiveRefreshOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        catalogPort = mock(ScoreboardCatalogPort.class);
        ingestionService = mock(ScoreboardIngestionService.class);
        orchestrator = new LiveRefreshOrchestrator(
                catalogPort, ingestionService, Clock.fixed(JUST_AFTER_MIDNIGHT, ZoneOffset.UTC));
    }

    @Test
    void doesNothingWhenNoCompetitionsAreLive() {
        when(catalogPort.findLiveCompetitionSlugs(JUST_AFTER_MIDNIGHT)).thenReturn(List.of());

        LiveRefreshTickSummary summary = orchestrator.runLiveRefreshTick();

        assertThat(summary).isEqualTo(new LiveRefreshTickSummary(0, 0, 0, false));
        verifyNoInteractions(ingestionService);
    }

    @Test
    void refreshesTwoDayUtcWindowAcrossMidnightRollover() {
        when(catalogPort.findLiveCompetitionSlugs(JUST_AFTER_MIDNIGHT)).thenReturn(List.of("eng.1", "uefa.champions"));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.LIVE_REFRESH), any(), any(), any()))
                .thenReturn(new CatalogSyncResult(4, 1));

        LiveRefreshTickSummary summary = orchestrator.runLiveRefreshTick();

        assertThat(summary).isEqualTo(new LiveRefreshTickSummary(2, 2, 0, false));
        LocalDate yesterday = LocalDate.of(2026, 12, 25);
        LocalDate today = LocalDate.of(2026, 12, 26);
        verify(ingestionService).ingestScoreboard(IngestRunType.LIVE_REFRESH, "eng.1", yesterday, today);
        verify(ingestionService).ingestScoreboard(IngestRunType.LIVE_REFRESH, "uefa.champions", yesterday, today);
    }

    @Test
    void isolatesSingleLeagueFailureAndContinuesRemainingLiveLeagues() {
        when(catalogPort.findLiveCompetitionSlugs(JUST_AFTER_MIDNIGHT)).thenReturn(List.of("eng.1", "esp.1"));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.LIVE_REFRESH), eq("eng.1"), any(), any()))
                .thenThrow(new UpstreamClientException("Malformed JSON", false));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.LIVE_REFRESH), eq("esp.1"), any(), any()))
                .thenReturn(new CatalogSyncResult(2, 0));

        LiveRefreshTickSummary summary = orchestrator.runLiveRefreshTick();

        assertThat(summary).isEqualTo(new LiveRefreshTickSummary(2, 1, 1, false));
        verify(ingestionService)
                .ingestScoreboard(
                        IngestRunType.LIVE_REFRESH, "esp.1", LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26));
    }

    @Test
    void abortsTickImmediatelyOnUpstreamUnavailable() {
        when(catalogPort.findLiveCompetitionSlugs(JUST_AFTER_MIDNIGHT)).thenReturn(List.of("eng.1", "esp.1"));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.LIVE_REFRESH), eq("eng.1"), any(), any()))
                .thenThrow(new UpstreamUnavailableException(
                        "espn",
                        UpstreamUnavailableException.Reason.CIRCUIT_OPEN,
                        "CircuitBreaker 'espn' is OPEN",
                        null));

        LiveRefreshTickSummary summary = orchestrator.runLiveRefreshTick();

        assertThat(summary).isEqualTo(new LiveRefreshTickSummary(2, 0, 0, true));
        verify(ingestionService, never()).ingestScoreboard(eq(IngestRunType.LIVE_REFRESH), eq("esp.1"), any(), any());
    }
}
