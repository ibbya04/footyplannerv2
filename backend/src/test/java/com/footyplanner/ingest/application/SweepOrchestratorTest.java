package com.footyplanner.ingest.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.footyplanner.ingest.domain.CatalogSyncResult;
import com.footyplanner.ingest.domain.IngestQueueItem;
import com.footyplanner.ingest.domain.IngestQueueRepository;
import com.footyplanner.ingest.domain.IngestQueueStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.ScoreboardCatalogPort;
import com.footyplanner.ingest.domain.UpstreamClientException;
import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SweepOrchestratorTest {

    private static final Instant NOW = Instant.parse("2026-12-25T12:00:00Z");
    private static final SweepPolicy POLICY = new SweepPolicy(
            5,
            2,
            Duration.ofHours(3),
            Duration.ofHours(12),
            Duration.ofHours(24),
            Duration.ofMinutes(15),
            Duration.ofHours(6));

    private ScoreboardCatalogPort catalogPort;
    private IngestQueueRepository queueRepository;
    private ScoreboardIngestionService ingestionService;
    private SweepOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        catalogPort = mock(ScoreboardCatalogPort.class);
        queueRepository = mock(IngestQueueRepository.class);
        ingestionService = mock(ScoreboardIngestionService.class);
        orchestrator =
                new SweepOrchestrator(catalogPort, queueRepository, ingestionService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void seedsRollingWindowAndPrunesPastMonthsBeforeDraining() {
        when(catalogPort.findActiveCompetitionSlugs()).thenReturn(List.of("eng.1", "esp.1"));
        when(queueRepository.seedMissing(List.of("eng.1", "esp.1"), List.of("2026-12", "2027-01", "2027-02"), NOW))
                .thenReturn(6);
        when(queueRepository.pruneBefore("2026-12")).thenReturn(2);
        when(queueRepository.findDue(NOW, 5)).thenReturn(List.of());

        SweepTickSummary summary = orchestrator.runSweepTick(POLICY);

        assertThat(summary).isEqualTo(new SweepTickSummary(6, 2, 0, 0, 0, false));
        verify(queueRepository).seedMissing(List.of("eng.1", "esp.1"), List.of("2026-12", "2027-01", "2027-02"), NOW);
        verify(queueRepository).pruneBefore("2026-12");
        verifyNoInteractions(ingestionService);
    }

    @Test
    void appliesTieredRefreshCadenceOnSuccess() {
        when(catalogPort.findActiveCompetitionSlugs()).thenReturn(List.of("eng.1"));
        IngestQueueItem currentMonth = new IngestQueueItem("eng.1", "2026-12", NOW, null, null, 0, null);
        IngestQueueItem nextMonth = new IngestQueueItem("eng.1", "2027-01", NOW, null, null, 0, null);
        IngestQueueItem futureMonth = new IngestQueueItem("eng.1", "2027-02", NOW, null, null, 0, null);
        when(queueRepository.findDue(NOW, 5)).thenReturn(List.of(currentMonth, nextMonth, futureMonth));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.SWEEP), eq("eng.1"), any(), any()))
                .thenReturn(new CatalogSyncResult(10, 1));

        SweepTickSummary summary = orchestrator.runSweepTick(POLICY);

        assertThat(summary).isEqualTo(new SweepTickSummary(0, 0, 3, 3, 0, false));
        verify(ingestionService)
                .ingestScoreboard(IngestRunType.SWEEP, "eng.1", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
        verify(ingestionService)
                .ingestScoreboard(IngestRunType.SWEEP, "eng.1", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31));
        verify(ingestionService)
                .ingestScoreboard(IngestRunType.SWEEP, "eng.1", LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28));

        ArgumentCaptor<IngestQueueItem> captor = ArgumentCaptor.forClass(IngestQueueItem.class);
        verify(queueRepository, times(3)).upsert(captor.capture());
        List<IngestQueueItem> saved = captor.getAllValues();

        assertThat(saved.get(0).nextDueAt()).isEqualTo(NOW.plus(Duration.ofHours(3)));
        assertThat(saved.get(1).nextDueAt()).isEqualTo(NOW.plus(Duration.ofHours(12)));
        assertThat(saved.get(2).nextDueAt()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        assertThat(saved).allSatisfy(item -> {
            assertThat(item.lastStatus()).isEqualTo(IngestQueueStatus.OK);
            assertThat(item.consecutiveErrors()).isZero();
            assertThat(item.lastError()).isNull();
            assertThat(item.lastFetchedAt()).isEqualTo(NOW);
        });
    }

    @Test
    void appliesExponentialBackoffUpToCapAndContinuesBatchOnItemError() {
        when(catalogPort.findActiveCompetitionSlugs()).thenReturn(List.of("eng.1", "esp.1", "ger.1"));
        IngestQueueItem firstError = new IngestQueueItem("eng.1", "2026-12", NOW, null, null, 0, null);
        IngestQueueItem cappedError =
                new IngestQueueItem("esp.1", "2026-12", NOW, NOW.minusSeconds(60), IngestQueueStatus.ERROR, 5, "old");
        IngestQueueItem healthy = new IngestQueueItem("ger.1", "2026-12", NOW, null, null, 0, null);
        when(queueRepository.findDue(NOW, 5)).thenReturn(List.of(firstError, cappedError, healthy));

        when(ingestionService.ingestScoreboard(eq(IngestRunType.SWEEP), eq("eng.1"), any(), any()))
                .thenThrow(new UpstreamClientException("HTTP 403", false));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.SWEEP), eq("esp.1"), any(), any()))
                .thenThrow(new UpstreamClientException("Malformed JSON", false));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.SWEEP), eq("ger.1"), any(), any()))
                .thenReturn(new CatalogSyncResult(8, 0));

        SweepTickSummary summary = orchestrator.runSweepTick(POLICY);

        assertThat(summary).isEqualTo(new SweepTickSummary(0, 0, 3, 1, 2, false));

        ArgumentCaptor<IngestQueueItem> captor = ArgumentCaptor.forClass(IngestQueueItem.class);
        verify(queueRepository, times(3)).upsert(captor.capture());
        List<IngestQueueItem> saved = captor.getAllValues();

        // 1st error -> 15m backoff
        assertThat(saved.get(0).competitionSlug()).isEqualTo("eng.1");
        assertThat(saved.get(0).consecutiveErrors()).isEqualTo(1);
        assertThat(saved.get(0).lastStatus()).isEqualTo(IngestQueueStatus.ERROR);
        assertThat(saved.get(0).lastError()).isEqualTo("HTTP 403");
        assertThat(saved.get(0).nextDueAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));

        // 6th error -> capped at 6h
        assertThat(saved.get(1).competitionSlug()).isEqualTo("esp.1");
        assertThat(saved.get(1).consecutiveErrors()).isEqualTo(6);
        assertThat(saved.get(1).nextDueAt()).isEqualTo(NOW.plus(Duration.ofHours(6)));

        // 3rd item still succeeded
        assertThat(saved.get(2).competitionSlug()).isEqualTo("ger.1");
        assertThat(saved.get(2).lastStatus()).isEqualTo(IngestQueueStatus.OK);
        assertThat(saved.get(2).consecutiveErrors()).isZero();
    }

    @Test
    void resetsConsecutiveErrorsAndLastErrorOnRecovery() {
        when(catalogPort.findActiveCompetitionSlugs()).thenReturn(List.of("eng.1"));
        IngestQueueItem recovering = new IngestQueueItem(
                "eng.1", "2026-12", NOW, NOW.minusSeconds(900), IngestQueueStatus.ERROR, 3, "HTTP 503");
        when(queueRepository.findDue(NOW, 5)).thenReturn(List.of(recovering));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.SWEEP), eq("eng.1"), any(), any()))
                .thenReturn(new CatalogSyncResult(12, 2));

        SweepTickSummary summary = orchestrator.runSweepTick(POLICY);

        assertThat(summary.succeeded()).isEqualTo(1);
        ArgumentCaptor<IngestQueueItem> captor = ArgumentCaptor.forClass(IngestQueueItem.class);
        verify(queueRepository).upsert(captor.capture());
        IngestQueueItem saved = captor.getValue();
        assertThat(saved.consecutiveErrors()).isZero();
        assertThat(saved.lastStatus()).isEqualTo(IngestQueueStatus.OK);
        assertThat(saved.lastError()).isNull();
        assertThat(saved.nextDueAt()).isEqualTo(NOW.plus(Duration.ofHours(3)));
    }

    @Test
    void abortsTickImmediatelyAndLeavesQueueRowUntouchedOnUpstreamUnavailable() {
        when(catalogPort.findActiveCompetitionSlugs()).thenReturn(List.of("eng.1", "esp.1", "ger.1"));
        IngestQueueItem item1 = new IngestQueueItem("eng.1", "2026-12", NOW, null, null, 0, null);
        IngestQueueItem item2 = new IngestQueueItem("esp.1", "2026-12", NOW, null, null, 0, null);
        IngestQueueItem item3 = new IngestQueueItem("ger.1", "2026-12", NOW, null, null, 0, null);
        when(queueRepository.findDue(NOW, 5)).thenReturn(List.of(item1, item2, item3));

        when(ingestionService.ingestScoreboard(eq(IngestRunType.SWEEP), eq("eng.1"), any(), any()))
                .thenReturn(new CatalogSyncResult(10, 0));
        when(ingestionService.ingestScoreboard(eq(IngestRunType.SWEEP), eq("esp.1"), any(), any()))
                .thenThrow(new UpstreamUnavailableException(
                        "espn",
                        UpstreamUnavailableException.Reason.CIRCUIT_OPEN,
                        "CircuitBreaker 'espn' is OPEN",
                        null));

        SweepTickSummary summary = orchestrator.runSweepTick(POLICY);

        assertThat(summary).isEqualTo(new SweepTickSummary(0, 0, 1, 1, 0, true));

        // Only item1 was updated; item2 was left untouched and item3 was never attempted
        ArgumentCaptor<IngestQueueItem> captor = ArgumentCaptor.forClass(IngestQueueItem.class);
        verify(queueRepository, times(1)).upsert(captor.capture());
        assertThat(captor.getValue().competitionSlug()).isEqualTo("eng.1");
        verify(ingestionService, never()).ingestScoreboard(eq(IngestRunType.SWEEP), eq("ger.1"), any(), any());
    }
}
