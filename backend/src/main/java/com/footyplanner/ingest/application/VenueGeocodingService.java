package com.footyplanner.ingest.application;

import com.footyplanner.ingest.domain.GeocodeResult;
import com.footyplanner.ingest.domain.GeocoderClient;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.PendingVenue;
import com.footyplanner.ingest.domain.VenueCatalogPort;
import com.footyplanner.ingest.domain.VenueGeocodingSummary;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Decoupled bounded batch job that geocodes ungeocoded venues via Photon and persists
 * outcomes back into {@code catalog} (ADR 0008).
 *
 * <p>Intentionally NOT {@code @Transactional} (ADR 0007): avoids holding a DB connection
 * open across Photon HTTP calls and ensures {@code ingest_runs} error audit rows survive
 * downstream failures.
 */
@Service
public class VenueGeocodingService {

    private static final int MAX_ERROR_LENGTH = 500;

    private final VenueCatalogPort venueCatalogPort;
    private final GeocoderClient geocoderClient;
    private final IngestRunRepository ingestRunRepository;

    public VenueGeocodingService(
            VenueCatalogPort venueCatalogPort, GeocoderClient geocoderClient, IngestRunRepository ingestRunRepository) {
        this.venueCatalogPort = Objects.requireNonNull(venueCatalogPort, "venueCatalogPort must not be null");
        this.geocoderClient = Objects.requireNonNull(geocoderClient, "geocoderClient must not be null");
        this.ingestRunRepository = Objects.requireNonNull(ingestRunRepository, "ingestRunRepository must not be null");
    }

    public VenueGeocodingSummary geocodePendingVenues(int batchSize, int maxAttempts) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }

        String target = "batch:" + batchSize + ",maxAttempts:" + maxAttempts;
        IngestRun run = ingestRunRepository.start(IngestRunType.GEOCODE, target);

        int attempted = 0;
        int geocoded = 0;

        try {
            List<PendingVenue> pendingVenues = venueCatalogPort.findPendingVenues(batchSize, maxAttempts);
            if (pendingVenues == null) {
                throw new IllegalStateException("Pending venues list must not be null");
            }

            for (PendingVenue venue : pendingVenues) {
                if (venue == null) {
                    throw new IllegalArgumentException("Pending venue must not be null");
                }

                Optional<GeocodeResult> result = geocoderClient.geocode(venue.name(), venue.city(), venue.country());
                Instant now = Instant.now();

                if (result.isPresent()) {
                    boolean updated = venueCatalogPort.recordGeocodeSuccess(venue.venueKey(), result.get(), now);
                    if (updated) {
                        geocoded++;
                    }
                } else {
                    venueCatalogPort.recordGeocodeMiss(venue.venueKey(), now);
                }
                attempted++;
            }

            ingestRunRepository.finish(run.id(), IngestRunStatus.OK, 0, 0, geocoded, 0, null);
            return new VenueGeocodingSummary(attempted, geocoded);
        } catch (RuntimeException e) {
            ingestRunRepository.finish(run.id(), IngestRunStatus.ERROR, 0, 0, geocoded, 0, formatError(e));
            throw e;
        }
    }

    private static String formatError(RuntimeException e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            message = e.getClass().getSimpleName();
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
