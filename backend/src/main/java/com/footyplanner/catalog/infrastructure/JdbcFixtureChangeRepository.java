package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.FixtureChange;
import com.footyplanner.catalog.domain.FixtureChangeRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcFixtureChangeRepository implements FixtureChangeRepository {

    private final JdbcClient jdbcClient;

    JdbcFixtureChangeRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public FixtureChange append(String fixtureEspnId, String changeType, String oldValue, String newValue) {
        return jdbcClient
                .sql(
                        """
                        INSERT INTO catalog.fixture_changes (fixture_espn_id, change_type, old_value, new_value)
                        VALUES (:fixtureEspnId, :changeType, :oldValue, :newValue)
                        RETURNING id, fixture_espn_id, change_type, old_value, new_value, detected_at
                        """)
                .param("fixtureEspnId", fixtureEspnId)
                .param("changeType", changeType)
                .param("oldValue", oldValue, Types.VARCHAR)
                .param("newValue", newValue, Types.VARCHAR)
                .query(JdbcFixtureChangeRepository::mapRow)
                .single();
    }

    @Override
    public List<FixtureChange> findByFixtureEspnId(String fixtureEspnId) {
        return jdbcClient
                .sql(
                        """
                        SELECT id, fixture_espn_id, change_type, old_value, new_value, detected_at
                        FROM catalog.fixture_changes
                        WHERE fixture_espn_id = :fixtureEspnId
                        ORDER BY detected_at DESC, id DESC
                        """)
                .param("fixtureEspnId", fixtureEspnId)
                .query(JdbcFixtureChangeRepository::mapRow)
                .list();
    }

    private static FixtureChange mapRow(ResultSet rs, int rowNum) throws SQLException {
        OffsetDateTime detectedAt = rs.getObject("detected_at", OffsetDateTime.class);
        return new FixtureChange(
                rs.getLong("id"),
                rs.getString("fixture_espn_id"),
                rs.getString("change_type"),
                rs.getString("old_value"),
                rs.getString("new_value"),
                detectedAt == null ? null : detectedAt.toInstant());
    }
}
