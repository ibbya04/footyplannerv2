package com.footyplanner.catalog.application;

import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.TeamRepository;
import com.footyplanner.catalog.domain.Venue;
import com.footyplanner.catalog.domain.VenuePrecision;
import com.footyplanner.catalog.domain.VenueRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns catalog-side transactional queries and updates for asynchronous enrichment jobs
 * (venue geocoding and crest copying).
 */
@Service
public class CatalogEnrichmentService {

    private final VenueRepository venueRepository;
    private final CompetitionRepository competitionRepository;
    private final TeamRepository teamRepository;

    public CatalogEnrichmentService(
            VenueRepository venueRepository,
            CompetitionRepository competitionRepository,
            TeamRepository teamRepository) {
        this.venueRepository = venueRepository;
        this.competitionRepository = competitionRepository;
        this.teamRepository = teamRepository;
    }

    @Transactional(readOnly = true)
    public List<Venue> findPendingGeocodeVenues(int limit, int maxAttempts) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        return venueRepository.findPendingGeocode(limit, maxAttempts);
    }

    @Transactional
    public boolean recordVenueGeocodeSuccess(
            String venueKey, double lat, double lng, VenuePrecision precision, Instant geocodedAt) {
        if (venueKey == null || venueKey.isBlank()) {
            throw new IllegalArgumentException("venueKey must not be blank");
        }
        if (lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("lat out of range [-90, 90]: " + lat);
        }
        if (lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("lng out of range [-180, 180]: " + lng);
        }
        Objects.requireNonNull(precision, "precision must not be null");
        Objects.requireNonNull(geocodedAt, "geocodedAt must not be null");
        return venueRepository.recordGeocodeSuccess(venueKey, lat, lng, precision, geocodedAt);
    }

    @Transactional
    public void recordVenueGeocodeMiss(String venueKey, Instant attemptedAt) {
        if (venueKey == null || venueKey.isBlank()) {
            throw new IllegalArgumentException("venueKey must not be blank");
        }
        Objects.requireNonNull(attemptedAt, "attemptedAt must not be null");
        venueRepository.recordGeocodeMiss(venueKey, attemptedAt);
    }

    @Transactional(readOnly = true)
    public List<Competition> findPendingCrestCompetitions(int limit, int maxAttempts) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        return competitionRepository.findPendingCrest(limit, maxAttempts);
    }

    @Transactional(readOnly = true)
    public List<Team> findPendingCrestTeams(int limit, int maxAttempts) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        return teamRepository.findPendingCrest(limit, maxAttempts);
    }

    @Transactional
    public void recordCompetitionCrestSuccess(String slug, String crestKey) {
        if (slug == null || slug.isBlank()) {
            throw new IllegalArgumentException("slug must not be blank");
        }
        if (crestKey == null || crestKey.isBlank()) {
            throw new IllegalArgumentException("crestKey must not be blank");
        }
        competitionRepository.recordCrestSuccess(slug, crestKey);
    }

    @Transactional
    public void recordCompetitionCrestMiss(String slug) {
        if (slug == null || slug.isBlank()) {
            throw new IllegalArgumentException("slug must not be blank");
        }
        competitionRepository.recordCrestMiss(slug);
    }

    @Transactional
    public void recordTeamCrestSuccess(String espnId, String crestKey) {
        if (espnId == null || espnId.isBlank()) {
            throw new IllegalArgumentException("espnId must not be blank");
        }
        if (crestKey == null || crestKey.isBlank()) {
            throw new IllegalArgumentException("crestKey must not be blank");
        }
        teamRepository.recordCrestSuccess(espnId, crestKey);
    }

    @Transactional
    public void recordTeamCrestMiss(String espnId) {
        if (espnId == null || espnId.isBlank()) {
            throw new IllegalArgumentException("espnId must not be blank");
        }
        teamRepository.recordCrestMiss(espnId);
    }
}
