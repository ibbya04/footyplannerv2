package com.footyplanner.catalog.infrastructure;

import com.footyplanner.catalog.domain.CatalogStatusRepository;
import com.footyplanner.catalog.domain.CatalogStatusSummary;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCatalogStatusRepository implements CatalogStatusRepository {

    private final JdbcClient jdbcClient;

    JdbcCatalogStatusRepository(JdbcClient jdbcClient) {
        this.jdbcClient = Objects.requireNonNull(jdbcClient, "jdbcClient must not be null");
    }

    @Override
    public CatalogStatusSummary getSummary() {
        return jdbcClient
                .sql(
                        """
                        SELECT
                            (SELECT COUNT(*) FROM catalog.competitions WHERE active = TRUE) AS active_competitions,
                            (SELECT COUNT(*) FROM catalog.fixtures) AS fixtures,
                            (SELECT COUNT(*) FROM catalog.venues) AS venues_total,
                            (SELECT COUNT(*) FROM catalog.venues WHERE location IS NOT NULL) AS venues_geocoded,
                            (SELECT COUNT(*) FROM catalog.teams) AS teams_total,
                            (SELECT COUNT(*) FROM catalog.teams WHERE crest_key IS NOT NULL) AS teams_with_crest
                        """)
                .query((rs, rowNum) -> new CatalogStatusSummary(
                        rs.getLong("active_competitions"),
                        rs.getLong("fixtures"),
                        rs.getLong("venues_total"),
                        rs.getLong("venues_geocoded"),
                        rs.getLong("teams_total"),
                        rs.getLong("teams_with_crest")))
                .single();
    }
}
