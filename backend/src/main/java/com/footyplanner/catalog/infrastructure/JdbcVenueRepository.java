package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.BoundingBox;
import com.footyplanner.catalog.domain.Venue;
import com.footyplanner.catalog.domain.VenuePrecision;
import com.footyplanner.catalog.domain.VenueRepository;
import com.footyplanner.catalog.domain.VenueSource;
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
class JdbcVenueRepository implements VenueRepository {

    private static final String SELECT_COLUMNS =
            """
            SELECT venue_key, name, city, country, lat, lng, precision, source,
                   geocode_attempts, last_geocoded_at, updated_at
            FROM catalog.venues
            """;

    private final JdbcClient jdbcClient;

    JdbcVenueRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Venue upsert(Venue venue) {
        return jdbcClient
                .sql(
                        """
                        INSERT INTO catalog.venues (
                            venue_key, name, city, country, lat, lng, precision, source,
                            geocode_attempts, last_geocoded_at, updated_at
                        )
                        SELECT
                            :venueKey,
                            :name,
                            :city,
                            :country,
                            COALESCE(o.lat, :lat),
                            COALESCE(o.lng, :lng),
                            COALESCE(o.precision, :precision),
                            CASE
                                WHEN o.venue_key IS NOT NULL THEN 'override'
                                ELSE :source
                            END,
                            :geocodeAttempts,
                            :lastGeocodedAt,
                            COALESCE(:updatedAt, now())
                        FROM (SELECT 1) AS single_row
                        LEFT JOIN catalog.venue_overrides o ON o.venue_key = :venueKey
                        ON CONFLICT (venue_key) DO UPDATE SET
                            name             = EXCLUDED.name,
                            city             = COALESCE(EXCLUDED.city, catalog.venues.city),
                            country          = COALESCE(EXCLUDED.country, catalog.venues.country),
                            lat              = COALESCE(EXCLUDED.lat, catalog.venues.lat),
                            lng              = COALESCE(EXCLUDED.lng, catalog.venues.lng),
                            precision        = COALESCE(EXCLUDED.precision, catalog.venues.precision),
                            source           = COALESCE(EXCLUDED.source, catalog.venues.source),
                            geocode_attempts = GREATEST(catalog.venues.geocode_attempts, EXCLUDED.geocode_attempts),
                            last_geocoded_at = COALESCE(EXCLUDED.last_geocoded_at, catalog.venues.last_geocoded_at),
                            updated_at       = now()
                        RETURNING venue_key, name, city, country, lat, lng, precision, source,
                                  geocode_attempts, last_geocoded_at, updated_at
                        """)
                .param("venueKey", venue.venueKey())
                .param("name", venue.name())
                .param("city", venue.city(), Types.VARCHAR)
                .param("country", venue.country(), Types.VARCHAR)
                .param("lat", venue.lat(), Types.DOUBLE)
                .param("lng", venue.lng(), Types.DOUBLE)
                .param(
                        "precision",
                        venue.precision() == null ? null : venue.precision().dbValue(),
                        Types.VARCHAR)
                .param("source", venue.source() == null ? null : venue.source().dbValue(), Types.VARCHAR)
                .param("geocodeAttempts", venue.geocodeAttempts())
                .param("lastGeocodedAt", toOffsetDateTime(venue.lastGeocodedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("updatedAt", toOffsetDateTime(venue.updatedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .query(JdbcVenueRepository::mapRow)
                .single();
    }

    @Override
    public Optional<Venue> findByVenueKey(String venueKey) {
        return jdbcClient
                .sql(SELECT_COLUMNS + "WHERE venue_key = :venueKey")
                .param("venueKey", venueKey)
                .query(JdbcVenueRepository::mapRow)
                .optional();
    }

    @Override
    public List<Venue> findPendingGeocode(int limit, int maxAttempts) {
        return jdbcClient
                .sql(
                        SELECT_COLUMNS
                                + """
                                WHERE lat IS NULL
                                  AND geocode_attempts < :maxAttempts
                                ORDER BY geocode_attempts ASC, updated_at ASC, venue_key ASC
                                LIMIT :limit
                                """)
                .param("maxAttempts", maxAttempts)
                .param("limit", limit)
                .query(JdbcVenueRepository::mapRow)
                .list();
    }

    @Override
    public boolean recordGeocodeSuccess(
            String venueKey, double lat, double lng, VenuePrecision precision, Instant geocodedAt) {
        int updated = jdbcClient
                .sql(
                        """
                        UPDATE catalog.venues
                        SET lat              = :lat,
                            lng              = :lng,
                            precision        = :precision,
                            source           = 'photon',
                            geocode_attempts = geocode_attempts + 1,
                            last_geocoded_at = :geocodedAt,
                            updated_at       = now()
                        WHERE venue_key = :venueKey
                          AND (source IS NULL OR source <> 'override')
                        """)
                .param("venueKey", venueKey)
                .param("lat", lat)
                .param("lng", lng)
                .param("precision", precision.dbValue())
                .param("geocodedAt", toOffsetDateTime(geocodedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
        return updated > 0;
    }

    @Override
    public void recordGeocodeMiss(String venueKey, Instant attemptedAt) {
        jdbcClient
                .sql(
                        """
                        UPDATE catalog.venues
                        SET geocode_attempts = geocode_attempts + 1,
                            last_geocoded_at = :attemptedAt,
                            updated_at       = now()
                        WHERE venue_key = :venueKey
                          AND lat IS NULL
                          AND (source IS NULL OR source <> 'override')
                        """)
                .param("venueKey", venueKey)
                .param("attemptedAt", toOffsetDateTime(attemptedAt), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    public List<Venue> findWithinRadius(double lat, double lng, double radiusMeters) {
        return jdbcClient
                .sql(
                        """
                        SELECT venue_key, name, city, country, lat, lng, precision, source,
                               geocode_attempts, last_geocoded_at, updated_at
                        FROM catalog.venues
                        WHERE location IS NOT NULL
                          AND ST_DWithin(
                              location,
                              ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                              :radiusMeters
                          )
                        ORDER BY ST_Distance(
                            location,
                            ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
                        ) ASC, venue_key ASC
                        """)
                .param("lat", lat)
                .param("lng", lng)
                .param("radiusMeters", radiusMeters)
                .query(JdbcVenueRepository::mapRow)
                .list();
    }

    @Override
    public List<Venue> findWithinViewport(BoundingBox box) {
        return jdbcClient
                .sql(
                        """
                        SELECT venue_key, name, city, country, lat, lng, precision, source,
                               geocode_attempts, last_geocoded_at, updated_at
                        FROM catalog.venues
                        WHERE location IS NOT NULL
                          AND ST_Intersects(
                              location,
                              ST_MakeEnvelope(:minLng, :minLat, :maxLng, :maxLat, 4326)::geography
                          )
                        ORDER BY venue_key ASC
                        """)
                .param("minLng", box.minLng())
                .param("minLat", box.minLat())
                .param("maxLng", box.maxLng())
                .param("maxLat", box.maxLat())
                .query(JdbcVenueRepository::mapRow)
                .list();
    }

    private static Venue mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Venue(
                rs.getString("venue_key"),
                rs.getString("name"),
                rs.getString("city"),
                rs.getString("country"),
                rs.getObject("lat", Double.class),
                rs.getObject("lng", Double.class),
                VenuePrecision.fromDb(rs.getString("precision")),
                VenueSource.fromDb(rs.getString("source")),
                rs.getInt("geocode_attempts"),
                toInstant(rs.getObject("last_geocoded_at", OffsetDateTime.class)),
                toInstant(rs.getObject("updated_at", OffsetDateTime.class)));
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(OffsetDateTime odt) {
        return odt == null ? null : odt.toInstant();
    }
}
