package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.BoundingBox;
import com.footyplanner.catalog.domain.FixtureQueryRepository;
import com.footyplanner.catalog.domain.FixtureSearchCriteria;
import com.footyplanner.catalog.domain.FixtureStatusState;
import com.footyplanner.catalog.domain.FixtureView;
import com.footyplanner.catalog.domain.FixtureView.TeamView;
import com.footyplanner.catalog.domain.FixtureView.VenueView;
import com.footyplanner.catalog.domain.PageResult;
import com.footyplanner.catalog.domain.RadiusFilter;
import com.footyplanner.catalog.domain.VenuePrecision;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcFixtureQueryRepository implements FixtureQueryRepository {

    private static final String BASE_SELECT_COLUMNS =
            """
            SELECT f.espn_id,
                   f.competition_slug,
                   f.kickoff_at,
                   f.time_valid,
                   f.neutral_site,
                   f.status_state,
                   f.status_name,
                   f.status_detail,
                   f.home_score,
                   f.away_score,
                   f.espn_url,
                   ht.espn_id       AS home_id,
                   ht.name          AS home_name,
                   ht.short_name    AS home_short_name,
                   ht.abbreviation  AS home_abbreviation,
                   ht.crest_key     AS home_crest_key,
                   ht.espn_logo_url AS home_espn_logo_url,
                   at.espn_id       AS away_id,
                   at.name          AS away_name,
                   at.short_name    AS away_short_name,
                   at.abbreviation  AS away_abbreviation,
                   at.crest_key     AS away_crest_key,
                   at.espn_logo_url AS away_espn_logo_url,
                   v.venue_key      AS venue_key,
                   v.name           AS venue_name,
                   v.city           AS venue_city,
                   v.country        AS venue_country,
                   v.lat            AS venue_lat,
                   v.lng            AS venue_lng,
                   v.precision      AS venue_precision,
            """;

    private static final String NULL_DISTANCE_COLUMN = "       CAST(NULL AS DOUBLE PRECISION) AS distance_meters\n";

    private static final String RADIUS_DISTANCE_COLUMN =
            """
                   ST_Distance(
                       v.location,
                       ST_SetSRID(ST_MakePoint(:radiusLng, :radiusLat), 4326)::geography
                   ) AS distance_meters
            """;

    private static final String FROM_JOIN_CLAUSE =
            """
            FROM catalog.fixtures f
            JOIN catalog.teams ht ON ht.espn_id = f.home_team_id
            JOIN catalog.teams at ON at.espn_id = f.away_team_id
            LEFT JOIN catalog.venues v ON v.venue_key = f.venue_key
            """;

    private final JdbcClient jdbcClient;

    JdbcFixtureQueryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    @Override
    public PageResult<FixtureView> search(FixtureSearchCriteria criteria) {
        Objects.requireNonNull(criteria, "criteria must not be null");

        WhereClause where = buildWhereClause(criteria);

        String countFrom;
        if (criteria.query() != null) {
            countFrom = FROM_JOIN_CLAUSE;
        } else if (criteria.hasSpatialFilter()) {
            countFrom = "FROM catalog.fixtures f\nJOIN catalog.venues v ON v.venue_key = f.venue_key\n";
        } else {
            countFrom = "FROM catalog.fixtures f\n";
        }
        String countSql = "SELECT COUNT(*) " + countFrom + where.sql();

        long totalElements = applyParams(jdbcClient.sql(countSql), where.params())
                .query(Long.class)
                .single();

        if (totalElements == 0) {
            return PageResult.of(List.of(), criteria.page(), criteria.size(), 0);
        }

        String distanceColumn = criteria.radius() != null ? RADIUS_DISTANCE_COLUMN : NULL_DISTANCE_COLUMN;
        String orderBy =
                switch (criteria.sort()) {
                    case KICKOFF_ASC -> "ORDER BY f.kickoff_at ASC, f.espn_id ASC";
                    case KICKOFF_DESC -> "ORDER BY f.kickoff_at DESC, f.espn_id ASC";
                    case DISTANCE_ASC -> "ORDER BY distance_meters ASC, f.kickoff_at ASC, f.espn_id ASC";
                };

        String pageSql = BASE_SELECT_COLUMNS
                + distanceColumn
                + FROM_JOIN_CLAUSE
                + where.sql()
                + "\n"
                + orderBy
                + "\nLIMIT :limit OFFSET :offset";

        Map<String, Object> pageParams = new LinkedHashMap<>(where.params());
        pageParams.put("limit", criteria.size());
        pageParams.put("offset", criteria.offset());

        List<FixtureView> items = applyParams(jdbcClient.sql(pageSql), pageParams)
                .query(JdbcFixtureQueryRepository::mapRow)
                .list();

        return PageResult.of(items, criteria.page(), criteria.size(), totalElements);
    }

    @Override
    public Optional<FixtureView> findById(String espnId) {
        Objects.requireNonNull(espnId, "espnId must not be null");
        String sql = BASE_SELECT_COLUMNS + NULL_DISTANCE_COLUMN + FROM_JOIN_CLAUSE + "WHERE f.espn_id = :espnId";
        return jdbcClient
                .sql(sql)
                .param("espnId", espnId)
                .query(JdbcFixtureQueryRepository::mapRow)
                .optional();
    }

    private static WhereClause buildWhereClause(FixtureSearchCriteria criteria) {
        StringBuilder sql = new StringBuilder("WHERE f.kickoff_at >= :fromInclusive AND f.kickoff_at < :toExclusive");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("fromInclusive", OffsetDateTime.ofInstant(criteria.fromInclusive(), ZoneOffset.UTC));
        params.put("toExclusive", OffsetDateTime.ofInstant(criteria.toExclusive(), ZoneOffset.UTC));

        if (!criteria.competitions().isEmpty()) {
            sql.append(" AND f.competition_slug IN (:competitions)");
            params.put("competitions", criteria.competitions());
        }

        if (!criteria.statuses().isEmpty()) {
            List<String> dbStatuses = criteria.statuses().stream()
                    .map(FixtureStatusState::dbValue)
                    .toList();
            sql.append(" AND f.status_state IN (:statuses)");
            params.put("statuses", dbStatuses);
        }

        if (criteria.query() != null) {
            sql.append(
                    """
                     AND (
                        ht.name ILIKE :query ESCAPE '\\'
                        OR ht.short_name ILIKE :query ESCAPE '\\'
                        OR at.name ILIKE :query ESCAPE '\\'
                        OR at.short_name ILIKE :query ESCAPE '\\'
                        OR v.name ILIKE :query ESCAPE '\\'
                        OR v.city ILIKE :query ESCAPE '\\'
                    )""");
            params.put("query", "%" + escapeLike(criteria.query()) + "%");
        }

        if (criteria.hasSpatialFilter()) {
            sql.append(" AND v.location IS NOT NULL");
        }

        RadiusFilter radius = criteria.radius();
        if (radius != null) {
            sql.append(
                    """
                     AND ST_DWithin(
                        v.location,
                        ST_SetSRID(ST_MakePoint(:radiusLng, :radiusLat), 4326)::geography,
                        :radiusMeters
                    )""");
            params.put("radiusLat", radius.lat());
            params.put("radiusLng", radius.lng());
            params.put("radiusMeters", radius.radiusMeters());
        }

        BoundingBox viewport = criteria.viewport();
        if (viewport != null) {
            sql.append(
                    """
                     AND ST_Intersects(
                        v.location,
                        ST_MakeEnvelope(:minLng, :minLat, :maxLng, :maxLat, 4326)::geography
                    )""");
            params.put("minLng", viewport.minLng());
            params.put("minLat", viewport.minLat());
            params.put("maxLng", viewport.maxLng());
            params.put("maxLat", viewport.maxLat());
        }

        return new WhereClause(sql.toString(), params);
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static JdbcClient.StatementSpec applyParams(JdbcClient.StatementSpec spec, Map<String, Object> params) {
        JdbcClient.StatementSpec current = spec;
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            current = current.param(entry.getKey(), entry.getValue());
        }
        return current;
    }

    private static FixtureView mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp kickoffTs = rs.getTimestamp("kickoff_at");
        Instant kickoffAt = kickoffTs.toInstant();

        TeamView home = new TeamView(
                rs.getString("home_id"),
                rs.getString("home_name"),
                rs.getString("home_short_name"),
                rs.getString("home_abbreviation"),
                rs.getString("home_crest_key"),
                rs.getString("home_espn_logo_url"));

        TeamView away = new TeamView(
                rs.getString("away_id"),
                rs.getString("away_name"),
                rs.getString("away_short_name"),
                rs.getString("away_abbreviation"),
                rs.getString("away_crest_key"),
                rs.getString("away_espn_logo_url"));

        String venueKey = rs.getString("venue_key");
        VenueView venue = venueKey == null
                ? null
                : new VenueView(
                        rs.getString("venue_name"),
                        rs.getString("venue_city"),
                        rs.getString("venue_country"),
                        rs.getObject("venue_lat", Double.class),
                        rs.getObject("venue_lng", Double.class),
                        VenuePrecision.fromDb(rs.getString("venue_precision")));

        Double distanceMeters = rs.getObject("distance_meters", Double.class);
        Double distanceKm = distanceMeters == null ? null : Math.round((distanceMeters / 1000.0) * 10.0) / 10.0;

        return new FixtureView(
                rs.getString("espn_id"),
                rs.getString("competition_slug"),
                kickoffAt,
                rs.getBoolean("time_valid"),
                FixtureStatusState.fromDb(rs.getString("status_state")),
                rs.getString("status_name"),
                rs.getString("status_detail"),
                home,
                away,
                rs.getObject("home_score", Integer.class),
                rs.getObject("away_score", Integer.class),
                venue,
                rs.getBoolean("neutral_site"),
                rs.getString("espn_url"),
                distanceKm);
    }

    private record WhereClause(String sql, Map<String, Object> params) {}
}
