package com.footyplanner.ingest.infrastructure;

import com.footyplanner.catalog.api.CatalogEnrichmentApi;
import com.footyplanner.catalog.api.VenuePrecisionDto;
import com.footyplanner.ingest.domain.GeocodePrecision;
import com.footyplanner.ingest.domain.GeocodeResult;
import com.footyplanner.ingest.domain.PendingVenue;
import com.footyplanner.ingest.domain.VenueCatalogPort;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Outbound adapter bridging {@code ingest.domain.VenueCatalogPort}
 * to {@code catalog.api.CatalogEnrichmentApi}.
 */
@Component
class VenueCatalogAdapter implements VenueCatalogPort {

    private final CatalogEnrichmentApi catalogEnrichmentApi;

    VenueCatalogAdapter(CatalogEnrichmentApi catalogEnrichmentApi) {
        this.catalogEnrichmentApi = catalogEnrichmentApi;
    }

    @Override
    public List<PendingVenue> findPendingVenues(int limit, int maxAttempts) {
        return catalogEnrichmentApi.findPendingGeocodeVenues(limit, maxAttempts).stream()
                .map(dto -> new PendingVenue(dto.venueKey(), dto.name(), dto.city(), dto.country()))
                .toList();
    }

    @Override
    public boolean recordGeocodeSuccess(String venueKey, GeocodeResult result, Instant geocodedAt) {
        Objects.requireNonNull(result, "result must not be null");
        return catalogEnrichmentApi.recordVenueGeocodeSuccess(
                venueKey,
                result.point().latitude(),
                result.point().longitude(),
                toPrecisionDto(result.precision()),
                geocodedAt);
    }

    @Override
    public void recordGeocodeMiss(String venueKey, Instant attemptedAt) {
        catalogEnrichmentApi.recordVenueGeocodeMiss(venueKey, attemptedAt);
    }

    private static VenuePrecisionDto toPrecisionDto(GeocodePrecision precision) {
        return switch (precision) {
            case STADIUM -> VenuePrecisionDto.STADIUM;
            case CITY -> VenuePrecisionDto.CITY;
        };
    }
}
