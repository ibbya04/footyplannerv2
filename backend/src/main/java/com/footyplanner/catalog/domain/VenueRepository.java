package com.footyplanner.catalog.domain;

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

    List<Venue> findWithinRadius(double lat, double lng, double radiusMeters);

    List<Venue> findWithinViewport(BoundingBox box);
}
