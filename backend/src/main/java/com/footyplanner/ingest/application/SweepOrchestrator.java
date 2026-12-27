package com.footyplanner.ingest.application;

import com.footyplanner.ingest.domain.IngestQueueItem;
import com.footyplanner.ingest.domain.IngestQueueRepository;
import com.footyplanner.ingest.domain.IngestQueueStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.ScoreboardCatalogPort;
import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Seeds and prunes {@code ingest.ingest_queue} across the rolling month horizon and
 * drains due competition-month buckets via {@link ScoreboardIngestionService} (ADR 0012).
 *
 * <p>Intentionally NOT {@code @Transactional} (ADR 0007): each item executes its own
 * ESPN HTTP call and updates its own queue row independently.
 */
@Service
public class SweepOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(SweepOrchestrator.class);
    private static final int MAX_ERROR_LENGTH = 500;

    private final ScoreboardCatalogPort scoreboardCatalogPort;
    private final IngestQueueRepository ingestQueueRepository;
    private final ScoreboardIngestionService scoreboardIngestionService;
    private final Clock clock;

    public SweepOrchestrator(
            ScoreboardCatalogPort scoreboardCatalogPort,
            IngestQueueRepository ingestQueueRepository,
            ScoreboardIngestionService scoreboardIngestionService,
            Clock clock) {
        this.scoreboardCatalogPort =
                Objects.requireNonNull(scoreboardCatalogPort, "scoreboardCatalogPort must not be null");
        this.ingestQueueRepository =
                Objects.requireNonNull(ingestQueueRepository, "ingestQueueRepository must not be null");
        this.scoreboardIngestionService =
                Objects.requireNonNull(scoreboardIngestionService, "scoreboardIngestionService must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public SweepTickSummary runSweepTick(SweepPolicy policy) {
        Objects.requireNonNull(policy, "policy must not be null");

        Instant now = clock.instant();
        YearMonth currentMonth = YearMonth.from(now.atZone(ZoneOffset.UTC));
        List<String> rollingMonths = buildRollingMonths(currentMonth, policy.monthsAhead());

        List<String> activeSlugs = scoreboardCatalogPort.findActiveCompetitionSlugs();
        int seeded = ingestQueueRepository.seedMissing(activeSlugs, rollingMonths, now);
        int pruned = ingestQueueRepository.pruneBefore(currentMonth.toString());

        List<IngestQueueItem> dueItems = ingestQueueRepository.findDue(now, policy.batchSize());
        int processed = 0;
        int succeeded = 0;
        int failed = 0;
        boolean abortedByUpstream = false;

        for (IngestQueueItem item : dueItems) {
            YearMonth itemMonth = YearMonth.parse(item.yearMonth());
            try {
                scoreboardIngestionService.ingestScoreboard(
                        IngestRunType.SWEEP, item.competitionSlug(), itemMonth.atDay(1), itemMonth.atEndOfMonth());

                Instant nextDueAt = now.plus(refreshIntervalFor(currentMonth, itemMonth, policy));
                ingestQueueRepository.upsert(new IngestQueueItem(
                        item.competitionSlug(), item.yearMonth(), nextDueAt, now, IngestQueueStatus.OK, 0, null));
                succeeded++;
                processed++;
            } catch (UpstreamUnavailableException e) {
                log.warn(
                        "Sweep tick paused on {}:{} — upstream unavailable ({})",
                        item.competitionSlug(),
                        item.yearMonth(),
                        e.getMessage());
                abortedByUpstream = true;
                break;
            } catch (RuntimeException e) {
                int nextConsecutiveErrors = item.consecutiveErrors() + 1;
                Duration backoff =
                        computeBackoff(nextConsecutiveErrors, policy.errorBackoffBase(), policy.errorBackoffMax());
                Instant nextDueAt = now.plus(backoff);
                log.warn(
                        "Sweep item {}:{} failed (consecutiveErrors={}, nextDueAt={}): {}",
                        item.competitionSlug(),
                        item.yearMonth(),
                        nextConsecutiveErrors,
                        nextDueAt,
                        e.getMessage());
                ingestQueueRepository.upsert(new IngestQueueItem(
                        item.competitionSlug(),
                        item.yearMonth(),
                        nextDueAt,
                        now,
                        IngestQueueStatus.ERROR,
                        nextConsecutiveErrors,
                        formatError(e)));
                failed++;
                processed++;
            }
        }

        return new SweepTickSummary(seeded, pruned, processed, succeeded, failed, abortedByUpstream);
    }

    private static List<String> buildRollingMonths(YearMonth currentMonth, int monthsAhead) {
        List<String> months = new ArrayList<>(monthsAhead + 1);
        for (int i = 0; i <= monthsAhead; i++) {
            months.add(currentMonth.plusMonths(i).toString());
        }
        return months;
    }

    private static Duration refreshIntervalFor(YearMonth currentMonth, YearMonth itemMonth, SweepPolicy policy) {
        long monthsDiff = (itemMonth.getYear() - currentMonth.getYear()) * 12L
                + (itemMonth.getMonthValue() - currentMonth.getMonthValue());
        if (monthsDiff <= 0) {
            return policy.currentMonthRefresh();
        }
        if (monthsDiff == 1) {
            return policy.nextMonthRefresh();
        }
        return policy.futureMonthRefresh();
    }

    private static Duration computeBackoff(int consecutiveErrors, Duration base, Duration max) {
        int exponent = Math.min(Math.max(consecutiveErrors - 1, 0), 30);
        long multiplier = 1L << exponent;
        long baseMillis = base.toMillis();
        long maxMillis = max.toMillis();
        if (baseMillis >= maxMillis || multiplier > maxMillis / baseMillis) {
            return max;
        }
        return Duration.ofMillis(baseMillis * multiplier);
    }

    private static String formatError(RuntimeException e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            message = e.getClass().getSimpleName();
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
