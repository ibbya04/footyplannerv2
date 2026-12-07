package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.VenueOverride;
import com.footyplanner.catalog.domain.VenueOverrideRepository;
import com.footyplanner.catalog.domain.VenuePrecision;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcVenueOverrideRepository implements VenueOverrideRepository {

    private final JdbcClient jdbcClient;

    JdbcVenueOverrideRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<VenueOverride> findAll() {
        return jdbcClient
                .sql("SELECT venue_key, lat, lng, precision, note FROM catalog.venue_overrides ORDER BY venue_key ASC")
                .query(JdbcVenueOverrideRepository::mapRow)
                .list();
    }

    @Override
    public Optional<VenueOverride> findByVenueKey(String venueKey) {
        return jdbcClient
                .sql(
                        "SELECT venue_key, lat, lng, precision, note FROM catalog.venue_overrides WHERE venue_key = :venueKey")
                .param("venueKey", venueKey)
                .query(JdbcVenueOverrideRepository::mapRow)
                .optional();
    }

    @Override
    public void upsert(VenueOverride override) {
        jdbcClient
                .sql(
                        """
                        WITH upserted AS (
                            INSERT INTO catalog.venue_overrides (venue_key, lat, lng, precision, note)
                            VALUES (:venueKey, :lat, :lng, :precision, :note)
                            ON CONFLICT (venue_key) DO UPDATE SET
                                lat       = EXCLUDED.lat,
                                lng       = EXCLUDED.lng,
                                precision = EXCLUDED.precision,
                                note      = EXCLUDED.note
                            RETURNING venue_key, lat, lng, precision
                        )
                        UPDATE catalog.venues v
                        SET lat        = u.lat,
                            lng        = u.lng,
                            precision  = u.precision,
                            source     = 'override',
                            updated_at = now()
                        FROM upserted u
                        WHERE v.venue_key = u.venue_key
                        """)
                .param("venueKey", override.venueKey())
                .param("lat", override.lat())
                .param("lng", override.lng())
                .param("precision", override.precision().dbValue())
                .param("note", override.note(), Types.VARCHAR)
                .update();
    }

    private static VenueOverride mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new VenueOverride(
                rs.getString("venue_key"),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                VenuePrecision.fromDb(rs.getString("precision")),
                rs.getString("note"));
    }
}
