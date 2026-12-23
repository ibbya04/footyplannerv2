package com.footyplanner.catalog.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface VenueRepository {

    /**
     * Upserts a venue while materializing any matching {@code catalog.venue_overrides} entry
     * directly onto {@code catalog.venues} so PostGIS {@code GiST} spatial queries always see
     * the winning coordinates.
     */
    Venue upsert(Venue venue);

    Optional<Venue> findByVenueKey(String venueKey);

    List<Venue> findPendingGeocode(int limit, int maxAttempts);

    /**
     * Records Photon coordinates for a venue unless it is already controlled by a manual override.
     *
     * @return {@code true} if the row was updated, {@code false} if missing or protected by an override
     */
    boolean recordGeocodeSuccess(String venueKey, double lat, double lng, VenuePrecision precision, Instant geocodedAt);

    void recordGeocodeMiss(String venueKey, Instant attemptedAt);

    List<Venue> findWithinRadius(double lat, double lng, double radiusMeters);

    List<Venue> findWithinViewport(BoundingBox box);
}
