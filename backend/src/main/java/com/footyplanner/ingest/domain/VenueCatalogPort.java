package com.footyplanner.ingest.domain;

import java.time.Instant;
import java.util.List;

/**
 * Outbound port owned by {@code ingest} for reading ungeocoded venues from {@code catalog}
 * and persisting geocode outcomes (ADR 0007, ADR 0008).
 */
public interface VenueCatalogPort {

    List<PendingVenue> findPendingVenues(int limit, int maxAttempts);

    boolean recordGeocodeSuccess(String venueKey, GeocodeResult result, Instant geocodedAt);

    void recordGeocodeMiss(String venueKey, Instant attemptedAt);
}
