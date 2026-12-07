package com.footyplanner.catalog.domain;

import java.time.Instant;
import java.util.Objects;

public record Fixture(
        String espnId,
        String competitionSlug,
        String homeTeamId,
        String awayTeamId,
        String venueKey,
        Instant kickoffAt,
        boolean timeValid,
        boolean neutralSite,
        FixtureStatusState statusState,
        String statusName,
        String statusDetail,
        Integer homeScore,
        Integer awayScore,
        String espnUrl,
        Instant lastSeenAt,
        Instant updatedAt) {

    public Fixture {
        Objects.requireNonNull(espnId, "espnId must not be null");
        Objects.requireNonNull(competitionSlug, "competitionSlug must not be null");
        Objects.requireNonNull(homeTeamId, "homeTeamId must not be null");
        Objects.requireNonNull(awayTeamId, "awayTeamId must not be null");
        Objects.requireNonNull(kickoffAt, "kickoffAt must not be null");
        Objects.requireNonNull(statusState, "statusState must not be null");
        Objects.requireNonNull(statusName, "statusName must not be null");
    }
}
