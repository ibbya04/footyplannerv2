package com.footyplanner.ingest.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record FetchedScoreboard(String competitionSlug, String competitionCrestUrl, List<Fixture> fixtures) {

    public FetchedScoreboard {
        requireNonBlank(competitionSlug, "competitionSlug");
        fixtures = List.copyOf(fixtures);
    }

    public enum Status {
        PRE,
        IN,
        POST
    }

    public record Team(String espnId, String name, String shortName, String abbreviation, String espnLogoUrl) {
        public Team {
            requireNonBlank(espnId, "espnId");
            requireNonBlank(name, "name");
        }
    }

    public record Venue(String externalId, String name, String city, String country) {
        public Venue {
            requireNonBlank(name, "name");
        }
    }

    public record Fixture(
            String espnId,
            String competitionSlug,
            Instant kickoffAt,
            boolean timeValid,
            boolean neutralSite,
            Status statusState,
            String statusName,
            String statusDetail,
            Team homeTeam,
            Team awayTeam,
            Integer homeScore,
            Integer awayScore,
            Venue venue,
            String espnUrl) {
        public Fixture {
            requireNonBlank(espnId, "espnId");
            requireNonBlank(competitionSlug, "competitionSlug");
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
