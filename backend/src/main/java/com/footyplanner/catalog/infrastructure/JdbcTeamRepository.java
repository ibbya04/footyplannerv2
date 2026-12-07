package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.TeamRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTeamRepository implements TeamRepository {

    private final JdbcClient jdbcClient;

    JdbcTeamRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void upsert(Team team) {
        jdbcClient
                .sql(
                        """
                        INSERT INTO catalog.teams (
                            espn_id, name, short_name, abbreviation,
                            espn_logo_url, crest_key, crest_attempts, updated_at
                        ) VALUES (
                            :espnId, :name, :shortName, :abbreviation,
                            :espnLogoUrl, :crestKey, :crestAttempts, COALESCE(:updatedAt, now())
                        )
                        ON CONFLICT (espn_id) DO UPDATE SET
                            name           = EXCLUDED.name,
                            short_name     = EXCLUDED.short_name,
                            abbreviation   = COALESCE(EXCLUDED.abbreviation, catalog.teams.abbreviation),
                            espn_logo_url  = COALESCE(EXCLUDED.espn_logo_url, catalog.teams.espn_logo_url),
                            crest_key      = COALESCE(EXCLUDED.crest_key, catalog.teams.crest_key),
                            crest_attempts = GREATEST(catalog.teams.crest_attempts, EXCLUDED.crest_attempts),
                            updated_at     = now()
                        """)
                .param("espnId", team.espnId())
                .param("name", team.name())
                .param("shortName", team.shortName())
                .param("abbreviation", team.abbreviation(), Types.VARCHAR)
                .param("espnLogoUrl", team.espnLogoUrl(), Types.VARCHAR)
                .param("crestKey", team.crestKey(), Types.VARCHAR)
                .param("crestAttempts", team.crestAttempts())
                .param("updatedAt", toOffsetDateTime(team.updatedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
    }

    @Override
    public Optional<Team> findByEspnId(String espnId) {
        return jdbcClient
                .sql(
                        """
                        SELECT espn_id, name, short_name, abbreviation,
                               espn_logo_url, crest_key, crest_attempts, updated_at
                        FROM catalog.teams
                        WHERE espn_id = :espnId
                        """)
                .param("espnId", espnId)
                .query(JdbcTeamRepository::mapRow)
                .optional();
    }

    private static Team mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Team(
                rs.getString("espn_id"),
                rs.getString("name"),
                rs.getString("short_name"),
                rs.getString("abbreviation"),
                rs.getString("espn_logo_url"),
                rs.getString("crest_key"),
                rs.getInt("crest_attempts"),
                toInstant(rs.getObject("updated_at", OffsetDateTime.class)));
    }

    private static OffsetDateTime toOffsetDateTime(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(OffsetDateTime odt) {
        return odt == null ? null : odt.toInstant();
    }
}
