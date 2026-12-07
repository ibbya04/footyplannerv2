package com.footyplanner.catalog.domain;

import java.time.Instant;
import java.util.Objects;

public record Venue(
        String venueKey,
        String name,
        String city,
        String country,
        Double lat,
        Double lng,
        VenuePrecision precision,
        VenueSource source,
        int geocodeAttempts,
        Instant lastGeocodedAt,
        Instant updatedAt) {

    public Venue {
        Objects.requireNonNull(venueKey, "venueKey must not be null");
        Objects.requireNonNull(name, "name must not be null");
        if ((lat == null) != (lng == null)) {
            throw new IllegalArgumentException("lat and lng must either both be null or both be non-null");
        }
        if (lat != null && (lat < -90.0 || lat > 90.0)) {
            throw new IllegalArgumentException("lat out of range [-90, 90]: " + lat);
        }
        if (lng != null && (lng < -180.0 || lng > 180.0)) {
            throw new IllegalArgumentException("lng out of range [-180, 180]: " + lng);
        }
    }

    public boolean hasCoordinates() {
        return lat != null && lng != null;
    }
}
