package com.footyplanner.catalog.domain;

import java.time.Instant;
import java.util.Objects;

public record FixtureView(
        String id,
        String competitionSlug,
        Instant kickoffAt,
        boolean timeConfirmed,
        FixtureStatusState statusState,
        String statusName,
        String statusDetail,
        TeamView home,
        TeamView away,
        Integer homeScore,
        Integer awayScore,
        VenueView venue,
        boolean neutralSite,
        String espnUrl,
        Double distanceKm) {

    public FixtureView {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(competitionSlug, "competitionSlug must not be null");
        Objects.requireNonNull(kickoffAt, "kickoffAt must not be null");
        Objects.requireNonNull(statusState, "statusState must not be null");
        Objects.requireNonNull(statusName, "statusName must not be null");
        Objects.requireNonNull(home, "home must not be null");
        Objects.requireNonNull(away, "away must not be null");
    }

    public record TeamView(
            String id, String name, String shortName, String abbreviation, String crestKey, String espnLogoUrl) {
        public TeamView {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(shortName, "shortName must not be null");
        }
    }

    public record VenueView(
            String name, String city, String country, Double lat, Double lng, VenuePrecision precision) {
        public VenueView {
            Objects.requireNonNull(name, "name must not be null");
        }
    }
}
