package com.footyplanner.catalog.api;

import com.footyplanner.catalog.application.CatalogQueryService;
import com.footyplanner.catalog.domain.CatalogStatusSummary;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Public read-only facade exposing aggregate catalog counts to other modules
 * (such as {@code ingest}'s status endpoint) without exposing {@code catalog} internals.
 */
@Component
public class CatalogStatusApi {

    private final CatalogQueryService catalogQueryService;

    public CatalogStatusApi(CatalogQueryService catalogQueryService) {
        this.catalogQueryService = Objects.requireNonNull(catalogQueryService, "catalogQueryService must not be null");
    }

    public CatalogStatusDto getStatus() {
        CatalogStatusSummary summary = catalogQueryService.getCatalogStatus();
        return new CatalogStatusDto(
                summary.activeCompetitions(),
                summary.fixtures(),
                summary.venuesTotal(),
                summary.venuesGeocoded(),
                summary.teamsTotal(),
                summary.teamsWithCrest());
    }
}
