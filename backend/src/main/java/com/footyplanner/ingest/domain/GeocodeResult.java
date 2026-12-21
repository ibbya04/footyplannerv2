package com.footyplanner.ingest.domain;

import java.util.Objects;

public record GeocodeResult(GeoPoint point, GeocodePrecision precision) {
    public GeocodeResult {
        Objects.requireNonNull(point, "point must not be null");
        Objects.requireNonNull(precision, "precision must not be null");
    }
}
