package com.footyplanner.catalog.api;

import com.footyplanner.catalog.application.CatalogEnrichmentService;
import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.VenuePrecision;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Public in-process facade for enrichment jobs in {@code ingest} to query pending
 * catalog entities and persist enrichment results without touching {@code catalog} internals.
 */
@Component
public class CatalogEnrichmentApi {

    private final CatalogEnrichmentService catalogEnrichmentService;

    public CatalogEnrichmentApi(CatalogEnrichmentService catalogEnrichmentService) {
        this.catalogEnrichmentService = catalogEnrichmentService;
    }

    public List<PendingVenueDto> findPendingGeocodeVenues(int limit, int maxAttempts) {
        return catalogEnrichmentService.findPendingGeocodeVenues(limit, maxAttempts).stream()
                .map(v -> new PendingVenueDto(v.venueKey(), v.name(), v.city(), v.country()))
                .toList();
    }

    public boolean recordVenueGeocodeSuccess(
            String venueKey, double lat, double lng, VenuePrecisionDto precision, Instant geocodedAt) {
        Objects.requireNonNull(precision, "precision must not be null");
        return catalogEnrichmentService.recordVenueGeocodeSuccess(
                venueKey, lat, lng, toDomainPrecision(precision), geocodedAt);
    }

    public void recordVenueGeocodeMiss(String venueKey, Instant attemptedAt) {
        catalogEnrichmentService.recordVenueGeocodeMiss(venueKey, attemptedAt);
    }

    public List<PendingCrestDto> findPendingCrests(int limit, int maxAttempts) {
        List<Competition> competitions = catalogEnrichmentService.findPendingCrestCompetitions(limit, maxAttempts);
        List<PendingCrestDto> results = new ArrayList<>(limit);
        for (Competition competition : competitions) {
            results.add(
                    new PendingCrestDto(CrestTargetTypeDto.COMPETITION, competition.slug(), competition.espnLogoUrl()));
        }

        int remaining = limit - results.size();
        if (remaining > 0) {
            List<Team> teams = catalogEnrichmentService.findPendingCrestTeams(remaining, maxAttempts);
            for (Team team : teams) {
                results.add(new PendingCrestDto(CrestTargetTypeDto.TEAM, team.espnId(), team.espnLogoUrl()));
            }
        }
        return List.copyOf(results);
    }

    public void recordCrestSuccess(CrestTargetTypeDto targetType, String entityId, String crestKey) {
        Objects.requireNonNull(targetType, "targetType must not be null");
        switch (targetType) {
            case COMPETITION -> catalogEnrichmentService.recordCompetitionCrestSuccess(entityId, crestKey);
            case TEAM -> catalogEnrichmentService.recordTeamCrestSuccess(entityId, crestKey);
        }
    }

    public void recordCrestMiss(CrestTargetTypeDto targetType, String entityId) {
        Objects.requireNonNull(targetType, "targetType must not be null");
        switch (targetType) {
            case COMPETITION -> catalogEnrichmentService.recordCompetitionCrestMiss(entityId);
            case TEAM -> catalogEnrichmentService.recordTeamCrestMiss(entityId);
        }
    }

    private static VenuePrecision toDomainPrecision(VenuePrecisionDto dto) {
        return switch (dto) {
            case STADIUM -> VenuePrecision.STADIUM;
            case CITY -> VenuePrecision.CITY;
        };
    }
}
