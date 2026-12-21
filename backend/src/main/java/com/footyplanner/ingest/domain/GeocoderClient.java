package com.footyplanner.ingest.domain;

import java.util.Optional;

public interface GeocoderClient {
    Optional<GeocodeResult> geocode(String venueName, String city, String country);
}
