package com.footyplanner.ingest.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.PostgresTestcontainersConfig;
import com.footyplanner.ingest.domain.IngestQueueItem;
import com.footyplanner.ingest.domain.IngestQueueRepository;
import com.footyplanner.ingest.domain.IngestQueueStatus;
import com.footyplanner.ingest.domain.IngestQueueSummary;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

@Tag("integration")
@Import(PostgresTestcontainersConfig.class)
@SpringBootTest
@Transactional
class IngestPersistenceIntegrationTest {

    @Autowired
    private IngestQueueRepository queueRepository;

    @Autowired
    private IngestRunRepository runRepository;

    @Autowired
    private JdbcClient jdbcClient;

    // --- IngestQueueRepository ---

    @Test
    void upsertsAndUpdatesQueueItemByCompositeKey() {
        Instant initialDue = Instant.parse("2026-11-01T10:00:00Z");
        queueRepository.upsert(new IngestQueueItem("eng.1", "2026-11", initialDue, null, null, 0, null));

        IngestQueueItem saved = queueRepository.findByKey("eng.1", "2026-11").orElseThrow();
        assertThat(saved.nextDueAt()).isEqualTo(initialDue);
        assertThat(saved.lastFetchedAt()).isNull();
        assertThat(saved.lastStatus()).isNull();
        assertThat(saved.consecutiveErrors()).isZero();

        Instant fetchedAt = Instant.parse("2026-11-01T10:05:00Z");
        Instant nextDue = Instant.parse("2026-11-01T16:05:00Z");
        queueRepository.upsert(
                new IngestQueueItem("eng.1", "2026-11", nextDue, fetchedAt, IngestQueueStatus.OK, 0, null));

        IngestQueueItem updated = queueRepository.findByKey("eng.1", "2026-11").orElseThrow();
        assertThat(updated.nextDueAt()).isEqualTo(nextDue);
        assertThat(updated.lastFetchedAt()).isEqualTo(fetchedAt);
        assertThat(updated.lastStatus()).isEqualTo(IngestQueueStatus.OK);
    }

    @Test
    void findDueReturnsOnlyOverdueItemsOrderedEarliestFirstWithLimit() {
        Instant dueFirst = Instant.parse("2026-11-01T10:00:00Z");
        Instant dueSecond = Instant.parse("2026-11-01T10:30:00Z");
        Instant notDueYet = Instant.parse("2026-11-01T12:00:00Z");
        Instant asOf = Instant.parse("2026-11-01T11:00:00Z");

        queueRepository.upsert(new IngestQueueItem("esp.1", "2026-11", dueSecond, null, null, 0, null));
        queueRepository.upsert(new IngestQueueItem("ger.1", "2026-11", notDueYet, null, null, 0, null));
        queueRepository.upsert(new IngestQueueItem("eng.1", "2026-11", dueFirst, null, null, 0, null));

        assertThat(queueRepository.findDue(asOf, 10))
                .extracting(IngestQueueItem::competitionSlug)
                .containsExactly("eng.1", "esp.1");

        assertThat(queueRepository.findDue(asOf, 1))
                .extracting(IngestQueueItem::competitionSlug)
                .containsExactly("eng.1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-13", "2026-00", "202611"})
    void rejectsInvalidYearMonthFormatAtDatabaseLevel(String invalidYearMonth) {
        Instant due = Instant.parse("2026-11-01T10:00:00Z");

        assertThatThrownBy(() -> queueRepository.upsert(
                        new IngestQueueItem("eng.1", invalidYearMonth, due, null, null, 0, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void seedMissingInsertsNewRowsWithoutOverwritingExistingStateAndPruneBeforeRemovesOldMonths() {
        Instant existingNextDue = Instant.parse("2026-12-26T00:00:00Z");
        Instant existingFetched = Instant.parse("2026-12-25T12:00:00Z");
        queueRepository.upsert(new IngestQueueItem(
                "eng.1", "2026-12", existingNextDue, existingFetched, IngestQueueStatus.ERROR, 2, "HTTP 503"));
        queueRepository.upsert(new IngestQueueItem("eng.1", "2026-11", existingNextDue, null, null, 0, null));

        Instant seedNow = Instant.parse("2026-12-25T13:00:00Z");
        int seeded = queueRepository.seedMissing(List.of("eng.1", "esp.1"), List.of("2026-12", "2027-01"), seedNow);

        // 4 combinations total minus 1 existing (eng.1, 2026-12) = 3 inserted
        assertThat(seeded).isEqualTo(3);

        // Existing row must remain completely untouched
        IngestQueueItem preserved =
                queueRepository.findByKey("eng.1", "2026-12").orElseThrow();
        assertThat(preserved.nextDueAt()).isEqualTo(existingNextDue);
        assertThat(preserved.lastFetchedAt()).isEqualTo(existingFetched);
        assertThat(preserved.lastStatus()).isEqualTo(IngestQueueStatus.ERROR);
        assertThat(preserved.consecutiveErrors()).isEqualTo(2);
        assertThat(preserved.lastError()).isEqualTo("HTTP 503");

        // Newly seeded row gets seedNow as default nextDueAt
        IngestQueueItem newlySeeded =
                queueRepository.findByKey("esp.1", "2027-01").orElseThrow();
        assertThat(newlySeeded.nextDueAt()).isEqualTo(seedNow);
        assertThat(newlySeeded.consecutiveErrors()).isZero();

        // Prune months older than 2026-12
        int pruned = queueRepository.pruneBefore("2026-12");
        assertThat(pruned).isEqualTo(1);
        assertThat(queueRepository.findByKey("eng.1", "2026-11")).isEmpty();
        assertThat(queueRepository.findByKey("eng.1", "2026-12")).isPresent();
        assertThat(queueRepository.findByKey("esp.1", "2027-01")).isPresent();
    }

    // --- IngestRunRepository ---

    @Test
    void startsFindsAndFinishesIngestRun() {
        String target = "eng.1/2026-11";
        IngestRunType runType = IngestRunType.SWEEP;

        IngestRun started = runRepository.start(runType, target);
        assertThat(started.id()).isGreaterThan(0L);
        assertThat(started.runType()).isEqualTo(runType);
        assertThat(started.target()).isEqualTo(target);
        assertThat(started.status()).isEqualTo(IngestRunStatus.RUNNING);
        assertThat(started.startedAt()).isNotNull();
        assertThat(started.finishedAt()).isNull();

        assertThat(runRepository.findById(started.id())).contains(started);

        runRepository.finish(started.id(), IngestRunStatus.OK, 12, 2, 1, 3, null);

        IngestRun finished = runRepository.findById(started.id()).orElseThrow();
        assertThat(finished.status()).isEqualTo(IngestRunStatus.OK);
        assertThat(finished.finishedAt()).isNotNull();
        assertThat(finished.fixturesUpserted()).isEqualTo(12);
        assertThat(finished.changesDetected()).isEqualTo(2);
        assertThat(finished.venuesGeocoded()).isEqualTo(1);
        assertThat(finished.crestsCopied()).isEqualTo(3);
    }

    @Test
    void findRecentReturnsNewestRunsFirstIncludingErrorRuns() {
        // TODO: start two runs (e.g. a SWEEP and a LIVE_REFRESH)
        IngestRun first = runRepository.start(IngestRunType.SWEEP, "eng.1/2026-11");
        IngestRun second = runRepository.start(IngestRunType.LIVE_REFRESH, "esp.1/2026-11");

        // TODO: finish the second run with IngestRunStatus.ERROR and an error message
        runRepository.finish(second.id(), IngestRunStatus.ERROR, 1, 1, 1, 1, "FAILED");

        // TODO: assert findRecent(1) returns the newest run with its ERROR status & errorMessage
        List<IngestRun> recent = runRepository.findRecent(1);
        assertThat(recent).hasSize(1);
        IngestRun firstResult = recent.getFirst();
        assertThat(firstResult.id()).isEqualTo(second.id());
        assertThat(firstResult.status()).isEqualTo(IngestRunStatus.ERROR);
        assertThat(firstResult.errorMessage()).isEqualTo("FAILED");

        // TODO: assert findRecent(10) returns newest-first order
        assertThat(runRepository.findRecent(10)).extracting(IngestRun::id).containsExactly(second.id(), first.id());
    }

    @Test
    void v4AllowsGeocodeAndCrestSyncRunTypesAndRejectsUnknownRunTypes() {
        IngestRun geocode = runRepository.start(IngestRunType.GEOCODE, "batch:10,maxAttempts:3");
        IngestRun crestSync = runRepository.start(IngestRunType.CREST_SYNC, "batch:25,maxAttempts:3");

        assertThat(geocode.runType()).isEqualTo(IngestRunType.GEOCODE);
        assertThat(crestSync.runType()).isEqualTo(IngestRunType.CREST_SYNC);

        assertThatThrownBy(() -> jdbcClient
                        .sql("INSERT INTO ingest.ingest_runs (run_type, status) VALUES ('invalid_type', 'running')")
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findLatestFinishedIgnoresRunningRunsAndReturnsMostRecentCompletedRun() {
        assertThat(runRepository.findLatestFinished()).isEmpty();

        IngestRun first = runRepository.start(IngestRunType.SWEEP, "eng.1/2026-11");
        runRepository.finish(first.id(), IngestRunStatus.OK, 10, 1, 0, 2, null);

        IngestRun second = runRepository.start(IngestRunType.LIVE_REFRESH, "esp.1/2026-11");
        runRepository.finish(second.id(), IngestRunStatus.ERROR, 0, 0, 0, 0, "ESPN 503");

        // In-flight run should NOT shadow the latest finished run
        runRepository.start(IngestRunType.SWEEP, "ger.1/2026-11");

        IngestRun latest = runRepository.findLatestFinished().orElseThrow();
        assertThat(latest.id()).isEqualTo(second.id());
        assertThat(latest.status()).isEqualTo(IngestRunStatus.ERROR);
        assertThat(latest.errorMessage()).isEqualTo("ESPN 503");
    }

    @Test
    void queueSummaryCountsTotalDueErroredAndNeverFetchedItems() {
        Instant asOf = Instant.parse("2026-11-01T12:00:00Z");

        // Due & never fetched
        queueRepository.upsert(
                new IngestQueueItem("eng.1", "2026-11", Instant.parse("2026-11-01T11:00:00Z"), null, null, 0, null));
        // Due & errored (fetched previously)
        queueRepository.upsert(new IngestQueueItem(
                "esp.1",
                "2026-11",
                Instant.parse("2026-11-01T12:00:00Z"),
                Instant.parse("2026-11-01T10:00:00Z"),
                IngestQueueStatus.ERROR,
                2,
                "HTTP 503"));
        // Not due yet & OK
        queueRepository.upsert(new IngestQueueItem(
                "ger.1",
                "2026-11",
                Instant.parse("2026-11-01T18:00:00Z"),
                Instant.parse("2026-11-01T11:30:00Z"),
                IngestQueueStatus.OK,
                0,
                null));

        IngestQueueSummary summary = queueRepository.getSummary(asOf);

        assertThat(summary.total()).isEqualTo(3);
        assertThat(summary.due()).isEqualTo(2);
        assertThat(summary.errored()).isEqualTo(1);
        assertThat(summary.neverFetched()).isEqualTo(1);
    }
}
