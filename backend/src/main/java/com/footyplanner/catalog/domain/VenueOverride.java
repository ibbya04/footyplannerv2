package com.footyplanner.catalog.domain;

import java.util.Objects;

public record VenueOverride(String venueKey, double lat, double lng, VenuePrecision precision, String note) {

    public VenueOverride {
        Objects.requireNonNull(venueKey, "venueKey must not be null");
        Objects.requireNonNull(precision, "precision must not be null");
        if (lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("lat out of range [-90, 90]: " + lat);
        }
        if (lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("lng out of range [-180, 180]: " + lng);
        }
    }
}
