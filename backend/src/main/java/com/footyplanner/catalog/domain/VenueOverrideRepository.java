package com.footyplanner.catalog.domain;

import java.util.List;
import java.util.Optional;

public interface VenueOverrideRepository {

    List<VenueOverride> findAll();

    Optional<VenueOverride> findByVenueKey(String venueKey);

    void upsert(VenueOverride override);
}
