package com.footyplanner.ingest.infrastructure;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.footyplanner.ingest.application.CrestSyncService;
import com.footyplanner.ingest.application.LiveRefreshOrchestrator;
import com.footyplanner.ingest.application.SweepOrchestrator;
import com.footyplanner.ingest.application.VenueGeocodingService;
import com.footyplanner.ingest.domain.UpstreamUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IngestSchedulerTest {

    private SweepOrchestrator sweepOrchestrator;
    private LiveRefreshOrchestrator liveRefreshOrchestrator;
    private VenueGeocodingService venueGeocodingService;
    private CrestSyncService crestSyncService;
    private IngestSchedulingProperties properties;
    private IngestScheduler scheduler;

    @BeforeEach
    void setUp() {
        sweepOrchestrator = mock(SweepOrchestrator.class);
        liveRefreshOrchestrator = mock(LiveRefreshOrchestrator.class);
        venueGeocodingService = mock(VenueGeocodingService.class);
        crestSyncService = mock(CrestSyncService.class);
        properties = new IngestSchedulingProperties(true, null, null, null, null);
        scheduler = new IngestScheduler(
                sweepOrchestrator, liveRefreshOrchestrator, venueGeocodingService, crestSyncService, properties);
    }

    @Test
    void delegatesAllFourScheduledTriggersWithConfiguredPolicyAndBatchSizes() {
        scheduler.runSweep();
        scheduler.runLiveRefresh();
        scheduler.runGeocode();
        scheduler.runCrestSync();

        verify(sweepOrchestrator).runSweepTick(properties.sweep().toPolicy());
        verify(liveRefreshOrchestrator).runLiveRefreshTick();
        verify(venueGeocodingService).geocodePendingVenues(10, 5);
        verify(crestSyncService).syncPendingCrests(20, 5);
    }

    @Test
    void catchesUpstreamUnavailableAndUnexpectedRuntimeExceptionsWithoutCrashingScheduler() {
        when(venueGeocodingService.geocodePendingVenues(10, 5))
                .thenThrow(new UpstreamUnavailableException(
                        "photon",
                        UpstreamUnavailableException.Reason.CIRCUIT_OPEN,
                        "CircuitBreaker 'photon' is OPEN",
                        null));
        when(crestSyncService.syncPendingCrests(20, 5)).thenThrow(new RuntimeException("MinIO down"));
        when(sweepOrchestrator.runSweepTick(properties.sweep().toPolicy())).thenThrow(new RuntimeException("DB blip"));
        when(liveRefreshOrchestrator.runLiveRefreshTick()).thenThrow(new RuntimeException("DB blip"));

        assertThatCode(() -> {
                    scheduler.runGeocode();
                    scheduler.runCrestSync();
                    scheduler.runSweep();
                    scheduler.runLiveRefresh();
                })
                .doesNotThrowAnyException();
    }
}
