package com.footyplanner.catalog.api;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Public cross-module command DTO accepted by {@link CatalogIngestionApi}.
 */
public record SyncScoreboardCommand(String competitionSlug, String competitionCrestUrl, List<FixtureDto> fixtures) {

    public SyncScoreboardCommand {
        requireNonBlank(competitionSlug, "competitionSlug");
        Objects.requireNonNull(fixtures, "fixtures must not be null");
        fixtures = List.copyOf(fixtures);
    }

    public enum StatusStateDto {
        PRE,
        IN,
        POST
    }

    public record TeamDto(String espnId, String name, String shortName, String abbreviation, String espnLogoUrl) {
        public TeamDto {
            requireNonBlank(espnId, "espnId");
            requireNonBlank(name, "name");
        }
    }

    public record VenueDto(String name, String city, String country) {
        public VenueDto {
            requireNonBlank(name, "name");
        }
    }

    public record FixtureDto(
            String espnId,
            Instant kickoffAt,
            boolean timeValid,
            boolean neutralSite,
            StatusStateDto statusState,
            String statusName,
            String statusDetail,
            TeamDto homeTeam,
            TeamDto awayTeam,
            Integer homeScore,
            Integer awayScore,
            VenueDto venue,
            String espnUrl) {
        public FixtureDto {
            requireNonBlank(espnId, "espnId");
            Objects.requireNonNull(kickoffAt, "kickoffAt must not be null");
            Objects.requireNonNull(statusState, "statusState must not be null");
            requireNonBlank(statusName, "statusName");
            Objects.requireNonNull(homeTeam, "homeTeam must not be null");
            Objects.requireNonNull(awayTeam, "awayTeam must not be null");
        }
    }

    private static void requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}
