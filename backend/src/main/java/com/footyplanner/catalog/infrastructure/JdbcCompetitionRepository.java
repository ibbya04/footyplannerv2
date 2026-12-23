package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCompetitionRepository implements CompetitionRepository {

    private static final String SELECT_COLUMNS =
            """
            SELECT slug, name, short_name, group_key, featured, sort_order,
                   tbc_weeks, tbc_text, tbc_tv, active, espn_logo_url, crest_key, crest_attempts
            FROM catalog.competitions
            """;

    private final JdbcClient jdbcClient;

    JdbcCompetitionRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<Competition> findAllActive() {
        return jdbcClient
                .sql(SELECT_COLUMNS + "WHERE active = TRUE ORDER BY sort_order ASC")
                .query(JdbcCompetitionRepository::mapRow)
                .list();
    }

    @Override
    public Optional<Competition> findBySlug(String slug) {
        return jdbcClient
                .sql(SELECT_COLUMNS + "WHERE slug = :slug")
                .param("slug", slug)
                .query(JdbcCompetitionRepository::mapRow)
                .optional();
    }

    @Override
    public void updateEspnLogoUrl(String slug, String espnLogoUrl) {
        jdbcClient
                .sql(
                        """
                        UPDATE catalog.competitions
                        SET espn_logo_url = :espnLogoUrl
                        WHERE slug = :slug
                          AND espn_logo_url IS DISTINCT FROM :espnLogoUrl
                        """)
                .param("slug", slug)
                .param("espnLogoUrl", espnLogoUrl)
                .update();
    }

    @Override
    public List<Competition> findPendingCrest(int limit, int maxAttempts) {
        return jdbcClient
                .sql(
                        SELECT_COLUMNS
                                + """
                                WHERE active = TRUE
                                  AND espn_logo_url IS NOT NULL
                                  AND crest_key IS NULL
                                  AND crest_attempts < :maxAttempts
                                ORDER BY crest_attempts ASC, sort_order ASC, slug ASC
                                LIMIT :limit
                                """)
                .param("maxAttempts", maxAttempts)
                .param("limit", limit)
                .query(JdbcCompetitionRepository::mapRow)
                .list();
    }

    @Override
    public void recordCrestSuccess(String slug, String crestKey) {
        jdbcClient
                .sql(
                        """
                        UPDATE catalog.competitions
                        SET crest_key      = :crestKey,
                            crest_attempts = crest_attempts + 1
                        WHERE slug = :slug
                        """)
                .param("slug", slug)
                .param("crestKey", crestKey)
                .update();
    }

    @Override
    public void recordCrestMiss(String slug) {
        jdbcClient
                .sql(
                        """
                        UPDATE catalog.competitions
                        SET crest_attempts = crest_attempts + 1
                        WHERE slug = :slug
                          AND crest_key IS NULL
                        """)
                .param("slug", slug)
                .update();
    }

    private static Competition mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Competition(
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("short_name"),
                rs.getString("group_key"),
                rs.getBoolean("featured"),
                rs.getInt("sort_order"),
                rs.getInt("tbc_weeks"),
                rs.getString("tbc_text"),
                rs.getBoolean("tbc_tv"),
                rs.getBoolean("active"),
                rs.getString("espn_logo_url"),
                rs.getString("crest_key"),
                rs.getInt("crest_attempts"));
    }
}
