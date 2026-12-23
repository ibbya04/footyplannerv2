package com.footyplanner.catalog.application;

import com.footyplanner.catalog.domain.FixtureStatusState;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ScoreboardSyncBatch(String competitionSlug, String competitionCrestUrl, List<FixtureInput> fixtures) {

    public ScoreboardSyncBatch {
        requireNonBlank(competitionSlug, "competitionSlug");
        Objects.requireNonNull(fixtures, "fixtures must not be null");
        fixtures = List.copyOf(fixtures);
    }

    public record TeamInput(String espnId, String name, String shortName, String abbreviation, String espnLogoUrl) {
        public TeamInput {
            requireNonBlank(espnId, "espnId");
            requireNonBlank(name, "name");
            shortName = (shortName == null || shortName.isBlank()) ? name : shortName;
        }
    }

    public record VenueInput(String name, String city, String country) {
        public VenueInput {
            requireNonBlank(name, "name");
        }
    }

    public record FixtureInput(
            String espnId,
            Instant kickoffAt,
            boolean timeValid,
            boolean neutralSite,
            FixtureStatusState statusState,
            String statusName,
            String statusDetail,
            TeamInput homeTeam,
            TeamInput awayTeam,
            Integer homeScore,
            Integer awayScore,
            VenueInput venue,
            String espnUrl) {
        public FixtureInput {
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
