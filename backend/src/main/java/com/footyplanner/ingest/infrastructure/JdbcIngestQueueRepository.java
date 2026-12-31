package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.domain.IngestQueueItem;
import com.footyplanner.ingest.domain.IngestQueueRepository;
import com.footyplanner.ingest.domain.IngestQueueStatus;
import com.footyplanner.ingest.domain.IngestQueueSummary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIngestQueueRepository implements IngestQueueRepository {

    private static final String SELECT_COLUMNS =
            """
            SELECT competition_slug, year_month, next_due_at, last_fetched_at,
                   last_status, consecutive_errors, last_error
            FROM ingest.ingest_queue
            """;

    private final JdbcClient jdbcClient;

    JdbcIngestQueueRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void upsert(IngestQueueItem item) {
        jdbcClient
                .sql(
                        """
                        INSERT INTO ingest.ingest_queue (
                            competition_slug, year_month, next_due_at, last_fetched_at,
                            last_status, consecutive_errors, last_error
                        ) VALUES (
                            :competitionSlug, :yearMonth, :nextDueAt, :lastFetchedAt,
                            :lastStatus, :consecutiveErrors, :lastError
                        )
                        ON CONFLICT (competition_slug, year_month) DO UPDATE SET
                            next_due_at        = EXCLUDED.next_due_at,
                            last_fetched_at    = EXCLUDED.last_fetched_at,
                            last_status        = EXCLUDED.last_status,
                            consecutive_errors = EXCLUDED.consecutive_errors,
                            last_error         = EXCLUDED.last_error
                        """)
                .param("competitionSlug", item.competitionSlug())
                .param("yearMonth", item.yearMonth())
                .param("nextDueAt", toOffsetDateTime(item.nextDueAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("lastFetchedAt", toOffsetDateTime(item.lastFetchedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param(
                        "lastStatus",
                        item.lastStatus() == null ? null : item.lastStatus().dbValue(),
                        Types.VARCHAR)
                .param("consecutiveErrors", item.consecutiveErrors())
                .param("lastError", item.lastError(), Types.VARCHAR)
                .update();
    }

    @Override
    public Optional<IngestQueueItem> findByKey(String competitionSlug, String yearMonth) {
        return jdbcClient
                .sql(SELECT_COLUMNS + "WHERE competition_slug = :competitionSlug AND year_month = :yearMonth")
                .param("competitionSlug", competitionSlug)
                .param("yearMonth", yearMonth)
                .query(JdbcIngestQueueRepository::mapRow)
                .optional();
    }

    @Override
    public List<IngestQueueItem> findDue(Instant asOf, int limit) {
        return jdbcClient
                .sql(
                        SELECT_COLUMNS
                                + """
                        WHERE next_due_at <= :asOf
                        ORDER BY next_due_at ASC, competition_slug ASC, year_month ASC
                        LIMIT :limit
                        """)
                .param("asOf", toOffsetDateTime(asOf), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("limit", limit)
                .query(JdbcIngestQueueRepository::mapRow)
                .list();
    }

    @Override
    public int seedMissing(List<String> competitionSlugs, List<String> yearMonths, Instant defaultNextDueAt) {
        if (competitionSlugs == null || competitionSlugs.isEmpty() || yearMonths == null || yearMonths.isEmpty()) {
            return 0;
        }
        OffsetDateTime nextDueAt = toOffsetDateTime(defaultNextDueAt);
        int inserted = 0;
        for (String slug : competitionSlugs) {
            for (String yearMonth : yearMonths) {
                inserted += jdbcClient
                        .sql(
                                """
                                INSERT INTO ingest.ingest_queue (competition_slug, year_month, next_due_at)
                                VALUES (:competitionSlug, :yearMonth, :nextDueAt)
                                ON CONFLICT (competition_slug, year_month) DO NOTHING
                                """)
                        .param("competitionSlug", slug)
                        .param("yearMonth", yearMonth)
                        .param("nextDueAt", nextDueAt, Types.TIMESTAMP_WITH_TIMEZONE)
                        .update();
            }
        }
        return inserted;
    }

    @Override
    public int pruneBefore(String minYearMonth) {
        return jdbcClient
                .sql("DELETE FROM ingest.ingest_queue WHERE year_month < :minYearMonth")
                .param("minYearMonth", minYearMonth)
                .update();
    }

    @Override
    public IngestQueueSummary getSummary(Instant asOf) {
        return jdbcClient
                .sql(
                        """
                        SELECT
                            COUNT(*) AS total,
                            COUNT(*) FILTER (WHERE next_due_at <= :asOf) AS due,
                            COUNT(*) FILTER (WHERE last_status = 'error') AS errored,
                            COUNT(*) FILTER (WHERE last_fetched_at IS NULL) AS never_fetched
                        FROM ingest.ingest_queue
                        """)
                .param("asOf", toOffsetDateTime(asOf), Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, rowNum) -> new IngestQueueSummary(
                        rs.getLong("total"), rs.getLong("due"), rs.getLong("errored"), rs.getLong("never_fetched")))
                .single();
    }

    private static IngestQueueItem mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new IngestQueueItem(
                rs.getString("competition_slug"),
                rs.getString("year_month"),
                toInstant(rs.getObject("next_due_at", OffsetDateTime.class)),
                toInstant(rs.getObject("last_fetched_at", OffsetDateTime.class)),
                IngestQueueStatus.fromDb(rs.getString("last_status")),
                rs.getInt("consecutive_errors"),
                rs.getString("last_error"));
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(OffsetDateTime odt) {
        return odt == null ? null : odt.toInstant();
    }
}
