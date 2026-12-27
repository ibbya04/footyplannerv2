package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.BoundingBox;
import com.footyplanner.catalog.domain.Fixture;
import com.footyplanner.catalog.domain.FixtureRepository;
import com.footyplanner.catalog.domain.FixtureStatusState;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcFixtureRepository implements FixtureRepository {

    private static final String SELECT_COLUMNS =
            """
            SELECT f.espn_id, f.competition_slug, f.home_team_id, f.away_team_id,
                   f.venue_key, f.kickoff_at, f.time_valid, f.neutral_site,
                   f.status_state, f.status_name, f.status_detail,
                   f.home_score, f.away_score, f.espn_url, f.last_seen_at, f.updated_at
            FROM catalog.fixtures f
            """;

    private final JdbcClient jdbcClient;

    JdbcFixtureRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void upsert(Fixture fixture) {
        jdbcClient
                .sql(
                        """
                        INSERT INTO catalog.fixtures (
                            espn_id, competition_slug, home_team_id, away_team_id, venue_key,
                            kickoff_at, time_valid, neutral_site,
                            status_state, status_name, status_detail,
                            home_score, away_score, espn_url, last_seen_at, updated_at
                        ) VALUES (
                            :espnId, :competitionSlug, :homeTeamId, :awayTeamId, :venueKey,
                            :kickoffAt, :timeValid, :neutralSite,
                            :statusState, :statusName, :statusDetail,
                            :homeScore, :awayScore, :espnUrl,
                            COALESCE(:lastSeenAt, now()), COALESCE(:updatedAt, now())
                        )
                        ON CONFLICT (espn_id) DO UPDATE SET
                            competition_slug = EXCLUDED.competition_slug,
                            home_team_id     = EXCLUDED.home_team_id,
                            away_team_id     = EXCLUDED.away_team_id,
                            venue_key        = EXCLUDED.venue_key,
                            kickoff_at       = EXCLUDED.kickoff_at,
                            time_valid       = EXCLUDED.time_valid,
                            neutral_site     = EXCLUDED.neutral_site,
                            status_state     = EXCLUDED.status_state,
                            status_name      = EXCLUDED.status_name,
                            status_detail    = EXCLUDED.status_detail,
                            home_score       = EXCLUDED.home_score,
                            away_score       = EXCLUDED.away_score,
                            espn_url         = EXCLUDED.espn_url,
                            last_seen_at     = EXCLUDED.last_seen_at,
                            updated_at       = now()
                        """)
                .param("espnId", fixture.espnId())
                .param("competitionSlug", fixture.competitionSlug())
                .param("homeTeamId", fixture.homeTeamId())
                .param("awayTeamId", fixture.awayTeamId())
                .param("venueKey", fixture.venueKey(), Types.VARCHAR)
                .param("kickoffAt", toOffsetDateTime(fixture.kickoffAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("timeValid", fixture.timeValid())
                .param("neutralSite", fixture.neutralSite())
                .param("statusState", fixture.statusState().dbValue())
                .param("statusName", fixture.statusName())
                .param("statusDetail", fixture.statusDetail(), Types.VARCHAR)
                .param("homeScore", fixture.homeScore(), Types.INTEGER)
                .param("awayScore", fixture.awayScore(), Types.INTEGER)
                .param("espnUrl", fixture.espnUrl(), Types.VARCHAR)
                .param("lastSeenAt", toOffsetDateTime(fixture.lastSeenAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("updatedAt", toOffsetDateTime(fixture.updatedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    public Optional<Fixture> findByEspnId(String espnId) {
        return jdbcClient
                .sql(SELECT_COLUMNS + "WHERE f.espn_id = :espnId")
                .param("espnId", espnId)
                .query(JdbcFixtureRepository::mapRow)
                .optional();
    }

    @Override
    public List<Fixture> findByKickoffBetween(Instant from, Instant to) {
        return jdbcClient
                .sql(
                        SELECT_COLUMNS
                                + """
                        WHERE f.kickoff_at >= :from AND f.kickoff_at <= :to
                        ORDER BY f.kickoff_at ASC, f.espn_id ASC
                        """)
                .param("from", toOffsetDateTime(from), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("to", toOffsetDateTime(to), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(JdbcFixtureRepository::mapRow)
                .list();
    }

    @Override
    public List<Fixture> findWithinRadius(double lat, double lng, double radiusMeters, Instant from, Instant to) {
        return jdbcClient
                .sql(
                        SELECT_COLUMNS
                                + """
                        JOIN catalog.venues v ON v.venue_key = f.venue_key
                        WHERE f.kickoff_at >= :from
                          AND f.kickoff_at <= :to
                          AND v.location IS NOT NULL
                          AND ST_DWithin(
                              v.location,
                              ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                              :radiusMeters
                          )
                        ORDER BY f.kickoff_at ASC, f.espn_id ASC
                        """)
                .param("lat", lat)
                .param("lng", lng)
                .param("radiusMeters", radiusMeters)
                .param("from", toOffsetDateTime(from), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("to", toOffsetDateTime(to), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(JdbcFixtureRepository::mapRow)
                .list();
    }

    @Override
    public List<Fixture> findWithinViewport(BoundingBox box, Instant from, Instant to) {
        return jdbcClient
                .sql(
                        SELECT_COLUMNS
                                + """
                        JOIN catalog.venues v ON v.venue_key = f.venue_key
                        WHERE f.kickoff_at >= :from
                          AND f.kickoff_at <= :to
                          AND v.location IS NOT NULL
                          AND ST_Intersects(
                              v.location,
                              ST_MakeEnvelope(:minLng, :minLat, :maxLng, :maxLat, 4326)::geography
                          )
                        ORDER BY f.kickoff_at ASC, f.espn_id ASC
                        """)
                .param("minLng", box.minLng())
                .param("minLat", box.minLat())
                .param("maxLng", box.maxLng())
                .param("maxLat", box.maxLat())
                .param("from", toOffsetDateTime(from), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("to", toOffsetDateTime(to), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(JdbcFixtureRepository::mapRow)
                .list();
    }

    @Override
    public List<String> findLiveCompetitionSlugs(Instant asOf) {
        Instant lookbackFrom = asOf.minus(Duration.ofHours(12));
        Instant preFrom = asOf.minus(Duration.ofHours(3));
        Instant preTo = asOf.plus(Duration.ofMinutes(15));

        return jdbcClient
                .sql(
                        """
                        SELECT DISTINCT f.competition_slug
                        FROM catalog.fixtures f
                        JOIN catalog.competitions c ON c.slug = f.competition_slug
                        WHERE c.active = TRUE
                          AND f.kickoff_at >= :lookbackFrom
                          AND (
                              f.status_state = 'in'
                              OR (
                                  f.status_state = 'pre'
                                  AND f.kickoff_at >= :preFrom
                                  AND f.kickoff_at <= :preTo
                              )
                          )
                        ORDER BY f.competition_slug ASC
                        """)
                .param("lookbackFrom", toOffsetDateTime(lookbackFrom), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("preFrom", toOffsetDateTime(preFrom), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("preTo", toOffsetDateTime(preTo), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(String.class)
                .list();
    }

    private static Fixture mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Fixture(
                rs.getString("espn_id"),
                rs.getString("competition_slug"),
                rs.getString("home_team_id"),
                rs.getString("away_team_id"),
                rs.getString("venue_key"),
                toInstant(rs.getObject("kickoff_at", OffsetDateTime.class)),
                rs.getBoolean("time_valid"),
                rs.getBoolean("neutral_site"),
                FixtureStatusState.fromDb(rs.getString("status_state")),
                rs.getString("status_name"),
                rs.getString("status_detail"),
                rs.getObject("home_score", Integer.class),
                rs.getObject("away_score", Integer.class),
                rs.getString("espn_url"),
                toInstant(rs.getObject("last_seen_at", OffsetDateTime.class)),
                toInstant(rs.getObject("updated_at", OffsetDateTime.class)));
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(OffsetDateTime odt) {
        return odt == null ? null : odt.toInstant();
    }
}
