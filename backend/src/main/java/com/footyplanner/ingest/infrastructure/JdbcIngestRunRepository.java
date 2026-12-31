package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcIngestRunRepository implements IngestRunRepository {

    private static final String SELECT_COLUMNS =
            """
            SELECT id, run_type, target, started_at, finished_at, status,
                   fixtures_upserted, changes_detected, venues_geocoded,
                   crests_copied, error_message
            FROM ingest.ingest_runs
            """;

    private final JdbcClient jdbcClient;

    JdbcIngestRunRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public IngestRun start(IngestRunType runType, String target) {
        return jdbcClient
                .sql(
                        """
                        INSERT INTO ingest.ingest_runs (run_type, target, status)
                        VALUES (:runType, :target, 'running')
                        RETURNING id, run_type, target, started_at, finished_at, status,
                                  fixtures_upserted, changes_detected, venues_geocoded,
                                  crests_copied, error_message
                        """)
                .param("runType", runType.dbValue())
                .param("target", target, Types.VARCHAR)
                .query(JdbcIngestRunRepository::mapRow)
                .single();
    }

    @Override
    public void finish(
            long id,
            IngestRunStatus status,
            int fixturesUpserted,
            int changesDetected,
            int venuesGeocoded,
            int crestsCopied,
            String errorMessage) {
        jdbcClient
                .sql(
                        """
                        UPDATE ingest.ingest_runs
                        SET finished_at       = now(),
                            status            = :status,
                            fixtures_upserted = :fixturesUpserted,
                            changes_detected  = :changesDetected,
                            venues_geocoded   = :venuesGeocoded,
                            crests_copied     = :crestsCopied,
                            error_message     = :errorMessage
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("status", status.dbValue())
                .param("fixturesUpserted", fixturesUpserted)
                .param("changesDetected", changesDetected)
                .param("venuesGeocoded", venuesGeocoded)
                .param("crestsCopied", crestsCopied)
                .param("errorMessage", errorMessage, Types.VARCHAR)
                .update();
    }

    @Override
    public Optional<IngestRun> findById(long id) {
        return jdbcClient
                .sql(SELECT_COLUMNS + "WHERE id = :id")
                .param("id", id)
                .query(JdbcIngestRunRepository::mapRow)
                .optional();
    }

    @Override
    public List<IngestRun> findRecent(int limit) {
        return jdbcClient
                .sql(SELECT_COLUMNS + "ORDER BY started_at DESC, id DESC LIMIT :limit")
                .param("limit", limit)
                .query(JdbcIngestRunRepository::mapRow)
                .list();
    }

    @Override
    public Optional<IngestRun> findLatestFinished() {
        return jdbcClient
                .sql(SELECT_COLUMNS + "WHERE finished_at IS NOT NULL ORDER BY finished_at DESC, id DESC LIMIT 1")
                .query(JdbcIngestRunRepository::mapRow)
                .optional();
    }

    private static IngestRun mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new IngestRun(
                rs.getLong("id"),
                IngestRunType.fromDb(rs.getString("run_type")),
                rs.getString("target"),
                toInstant(rs.getObject("started_at", OffsetDateTime.class)),
                toInstant(rs.getObject("finished_at", OffsetDateTime.class)),
                IngestRunStatus.fromDb(rs.getString("status")),
                rs.getInt("fixtures_upserted"),
                rs.getInt("changes_detected"),
                rs.getInt("venues_geocoded"),
                rs.getInt("crests_copied"),
                rs.getString("error_message"));
    }

    private static Instant toInstant(OffsetDateTime odt) {
        return odt == null ? null : odt.toInstant();
    }
}
