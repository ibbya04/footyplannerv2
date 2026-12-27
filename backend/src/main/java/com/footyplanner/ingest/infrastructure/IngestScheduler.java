package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.application.CrestSyncService;
import com.footyplanner.ingest.application.LiveRefreshOrchestrator;
import com.footyplanner.ingest.application.SweepOrchestrator;
import com.footyplanner.ingest.application.VenueGeocodingService;
import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Thin {@code @Scheduled(fixedDelay)} triggers delegating to {@code ingest.application}
 * orchestrators and enrichment services (ADR 0012).
 */
@Component
@ConditionalOnProperty(name = "ingest.scheduling.enabled", havingValue = "true", matchIfMissing = true)
class IngestScheduler {

    private static final Logger log = LoggerFactory.getLogger(IngestScheduler.class);

    private final SweepOrchestrator sweepOrchestrator;
    private final LiveRefreshOrchestrator liveRefreshOrchestrator;
    private final VenueGeocodingService venueGeocodingService;
    private final CrestSyncService crestSyncService;
    private final IngestSchedulingProperties properties;

    IngestScheduler(
            SweepOrchestrator sweepOrchestrator,
            LiveRefreshOrchestrator liveRefreshOrchestrator,
            VenueGeocodingService venueGeocodingService,
            CrestSyncService crestSyncService,
            IngestSchedulingProperties properties) {
        this.sweepOrchestrator = Objects.requireNonNull(sweepOrchestrator, "sweepOrchestrator must not be null");
        this.liveRefreshOrchestrator =
                Objects.requireNonNull(liveRefreshOrchestrator, "liveRefreshOrchestrator must not be null");
        this.venueGeocodingService =
                Objects.requireNonNull(venueGeocodingService, "venueGeocodingService must not be null");
        this.crestSyncService = Objects.requireNonNull(crestSyncService, "crestSyncService must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Scheduled(fixedDelayString = "${ingest.scheduling.sweep.fixed-delay:1m}")
    void runSweep() {
        try {
            sweepOrchestrator.runSweepTick(properties.sweep().toPolicy());
        } catch (RuntimeException e) {
            log.warn("Sweep tick failed unexpectedly: {}", e.getMessage(), e);
        }
    }

    @Scheduled(fixedDelayString = "${ingest.scheduling.live-refresh.fixed-delay:1m}")
    void runLiveRefresh() {
        try {
            liveRefreshOrchestrator.runLiveRefreshTick();
        } catch (RuntimeException e) {
            log.warn("Live refresh tick failed unexpectedly: {}", e.getMessage(), e);
        }
    }

    @Scheduled(fixedDelayString = "${ingest.scheduling.geocode.fixed-delay:2m}")
    void runGeocode() {
        try {
            venueGeocodingService.geocodePendingVenues(
                    properties.geocode().batchSize(), properties.geocode().maxAttempts());
        } catch (UpstreamUnavailableException e) {
            log.warn("Geocode tick paused — upstream unavailable ({})", e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Geocode tick failed: {}", e.getMessage(), e);
        }
    }

    @Scheduled(fixedDelayString = "${ingest.scheduling.crest-sync.fixed-delay:2m}")
    void runCrestSync() {
        try {
            crestSyncService.syncPendingCrests(
                    properties.crestSync().batchSize(), properties.crestSync().maxAttempts());
        } catch (UpstreamUnavailableException e) {
            log.warn("Crest sync tick paused — upstream unavailable ({})", e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Crest sync tick failed: {}", e.getMessage(), e);
        }
    }
}
