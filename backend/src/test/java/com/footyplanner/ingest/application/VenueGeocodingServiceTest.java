package com.footyplanner.ingest.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.footyplanner.ingest.domain.GeoPoint;
import com.footyplanner.ingest.domain.GeocodePrecision;
import com.footyplanner.ingest.domain.GeocodeResult;
import com.footyplanner.ingest.domain.GeocoderClient;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.PendingVenue;
import com.footyplanner.ingest.domain.UpstreamClientException;
import com.footyplanner.ingest.domain.VenueCatalogPort;
import com.footyplanner.ingest.domain.VenueGeocodingSummary;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class VenueGeocodingServiceTest {

    private static final String TARGET = "batch:10,maxAttempts:3";

    @Mock
    private VenueCatalogPort catalogPort;

    @Mock
    private GeocoderClient geocoderClient;

    @Mock
    private IngestRunRepository ingestRunRepository;

    private VenueGeocodingService service;

    @BeforeEach
    void setUp() {
        service = new VenueGeocodingService(catalogPort, geocoderClient, ingestRunRepository);
    }

    @Test
    void happyPathGeocodesPendingVenuesAndRecordsOkRun() {
        PendingVenue emirates =
                new PendingVenue("emirates stadium|london|england", "Emirates Stadium", "London", "England");
        PendingVenue anfield = new PendingVenue("anfield|liverpool|england", "Anfield", "Liverpool", "England");
        GeocodeResult emiratesCoords = new GeocodeResult(new GeoPoint(51.55504, -0.1084), GeocodePrecision.STADIUM);
        GeocodeResult anfieldCoords = new GeocodeResult(new GeoPoint(53.4309, -2.96097), GeocodePrecision.STADIUM);

        when(ingestRunRepository.start(IngestRunType.GEOCODE, TARGET)).thenReturn(runningRun(1L));
        when(catalogPort.findPendingVenues(10, 3)).thenReturn(List.of(emirates, anfield));
        when(geocoderClient.geocode("Emirates Stadium", "London", "England")).thenReturn(Optional.of(emiratesCoords));
        when(geocoderClient.geocode("Anfield", "Liverpool", "England")).thenReturn(Optional.of(anfieldCoords));
        when(catalogPort.recordGeocodeSuccess(eq(emirates.venueKey()), eq(emiratesCoords), any(Instant.class)))
                .thenReturn(true);
        when(catalogPort.recordGeocodeSuccess(eq(anfield.venueKey()), eq(anfieldCoords), any(Instant.class)))
                .thenReturn(true);

        VenueGeocodingSummary summary = service.geocodePendingVenues(10, 3);

        assertThat(summary).isEqualTo(new VenueGeocodingSummary(2, 2));
        verify(ingestRunRepository).start(IngestRunType.GEOCODE, TARGET);
        verify(ingestRunRepository).finish(1L, IngestRunStatus.OK, 0, 0, 2, 0, null);
    }

    @Test
    void emptyPendingBatchRecordsOkRunWithoutCallingGeocoder() {
        when(ingestRunRepository.start(IngestRunType.GEOCODE, TARGET)).thenReturn(runningRun(2L));
        when(catalogPort.findPendingVenues(10, 3)).thenReturn(List.of());

        VenueGeocodingSummary summary = service.geocodePendingVenues(10, 3);

        assertThat(summary).isEqualTo(new VenueGeocodingSummary(0, 0));
        verifyNoInteractions(geocoderClient);
        verify(ingestRunRepository).finish(2L, IngestRunStatus.OK, 0, 0, 0, 0, null);
    }

    @Test
    void invalidBatchParametersFailFastBeforeTouchingCollaborators() {
        assertThatThrownBy(() -> service.geocodePendingVenues(0, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.geocodePendingVenues(-1, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.geocodePendingVenues(10, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.geocodePendingVenues(10, -2)).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(catalogPort, geocoderClient, ingestRunRepository);
    }

    @Test
    void pendingVenueRejectsNullOrBlankKeyAndNameFailFast() {
        assertThatThrownBy(() -> new PendingVenue(null, "Anfield", "Liverpool", "England"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PendingVenue("  ", "Anfield", "Liverpool", "England"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PendingVenue("anfield|liverpool|england", null, "Liverpool", "England"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PendingVenue("anfield|liverpool|england", " ", "Liverpool", "England"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nullEntryInPendingVenuesFailsFastBeforeCallingGeocoderAndRecordsErrorRun() {
        when(ingestRunRepository.start(IngestRunType.GEOCODE, TARGET)).thenReturn(runningRun(3L));
        when(catalogPort.findPendingVenues(10, 3)).thenReturn(Arrays.asList((PendingVenue) null));

        assertThatThrownBy(() -> service.geocodePendingVenues(10, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Pending venue must not be null");

        verifyNoInteractions(geocoderClient);
        verify(ingestRunRepository).finish(3L, IngestRunStatus.ERROR, 0, 0, 0, 0, "Pending venue must not be null");
    }

    @Test
    void photonMissRecordsAttemptAndContinuesProcessingBatch() {
        PendingVenue unknown = new PendingVenue("mystery park|nowhere|england", "Mystery Park", "Nowhere", "England");
        PendingVenue anfield = new PendingVenue("anfield|liverpool|england", "Anfield", "Liverpool", "England");
        GeocodeResult anfieldCoords = new GeocodeResult(new GeoPoint(53.4309, -2.96097), GeocodePrecision.STADIUM);

        when(ingestRunRepository.start(IngestRunType.GEOCODE, TARGET)).thenReturn(runningRun(4L));
        when(catalogPort.findPendingVenues(10, 3)).thenReturn(List.of(unknown, anfield));
        when(geocoderClient.geocode("Mystery Park", "Nowhere", "England")).thenReturn(Optional.empty());
        when(geocoderClient.geocode("Anfield", "Liverpool", "England")).thenReturn(Optional.of(anfieldCoords));
        when(catalogPort.recordGeocodeSuccess(eq(anfield.venueKey()), eq(anfieldCoords), any(Instant.class)))
                .thenReturn(true);

        VenueGeocodingSummary summary = service.geocodePendingVenues(10, 3);

        assertThat(summary).isEqualTo(new VenueGeocodingSummary(2, 1));
        verify(catalogPort).recordGeocodeMiss(eq(unknown.venueKey()), any(Instant.class));
        verify(catalogPort).recordGeocodeSuccess(eq(anfield.venueKey()), eq(anfieldCoords), any(Instant.class));
        verify(ingestRunRepository).finish(4L, IngestRunStatus.OK, 0, 0, 1, 0, null);
    }

    @Test
    void photonSystemicErrorAbortsBatchWithoutTouchingRemainingVenuesAndRecordsErrorRun() {
        PendingVenue emirates =
                new PendingVenue("emirates stadium|london|england", "Emirates Stadium", "London", "England");
        PendingVenue anfield = new PendingVenue("anfield|liverpool|england", "Anfield", "Liverpool", "England");
        PendingVenue campNou = new PendingVenue("camp nou|barcelona|spain", "Camp Nou", "Barcelona", "Spain");
        GeocodeResult emiratesCoords = new GeocodeResult(new GeoPoint(51.55504, -0.1084), GeocodePrecision.STADIUM);
        UpstreamClientException rateLimit =
                new UpstreamClientException("Photon geocode request failed with HTTP 429", true);

        when(ingestRunRepository.start(IngestRunType.GEOCODE, TARGET)).thenReturn(runningRun(5L));
        when(catalogPort.findPendingVenues(10, 3)).thenReturn(List.of(emirates, anfield, campNou));
        when(geocoderClient.geocode("Emirates Stadium", "London", "England")).thenReturn(Optional.of(emiratesCoords));
        when(catalogPort.recordGeocodeSuccess(eq(emirates.venueKey()), eq(emiratesCoords), any(Instant.class)))
                .thenReturn(true);
        when(geocoderClient.geocode("Anfield", "Liverpool", "England")).thenThrow(rateLimit);

        assertThatThrownBy(() -> service.geocodePendingVenues(10, 3)).isSameAs(rateLimit);

        verify(geocoderClient).geocode("Emirates Stadium", "London", "England");
        verify(geocoderClient).geocode("Anfield", "Liverpool", "England");
        verifyNoMoreInteractions(geocoderClient);
        verify(catalogPort).findPendingVenues(10, 3);
        verify(catalogPort).recordGeocodeSuccess(eq(emirates.venueKey()), eq(emiratesCoords), any(Instant.class));
        verifyNoMoreInteractions(catalogPort);
        verify(ingestRunRepository)
                .finish(5L, IngestRunStatus.ERROR, 0, 0, 1, 0, "Photon geocode request failed with HTTP 429");
    }

    @Test
    void catalogWriteFailureAbortsBatchAndRecordsErrorRunWithPartialCount() {
        PendingVenue emirates =
                new PendingVenue("emirates stadium|london|england", "Emirates Stadium", "London", "England");
        PendingVenue anfield = new PendingVenue("anfield|liverpool|england", "Anfield", "Liverpool", "England");
        GeocodeResult emiratesCoords = new GeocodeResult(new GeoPoint(51.55504, -0.1084), GeocodePrecision.STADIUM);
        GeocodeResult anfieldCoords = new GeocodeResult(new GeoPoint(53.4309, -2.96097), GeocodePrecision.STADIUM);
        IllegalStateException dbFailure = new IllegalStateException("DB connection lost");

        when(ingestRunRepository.start(IngestRunType.GEOCODE, TARGET)).thenReturn(runningRun(6L));
        when(catalogPort.findPendingVenues(10, 3)).thenReturn(List.of(emirates, anfield));
        when(geocoderClient.geocode("Emirates Stadium", "London", "England")).thenReturn(Optional.of(emiratesCoords));
        when(catalogPort.recordGeocodeSuccess(eq(emirates.venueKey()), eq(emiratesCoords), any(Instant.class)))
                .thenReturn(true);
        when(geocoderClient.geocode("Anfield", "Liverpool", "England")).thenReturn(Optional.of(anfieldCoords));
        when(catalogPort.recordGeocodeSuccess(eq(anfield.venueKey()), eq(anfieldCoords), any(Instant.class)))
                .thenThrow(dbFailure);

        assertThatThrownBy(() -> service.geocodePendingVenues(10, 3)).isSameAs(dbFailure);

        verify(ingestRunRepository).finish(6L, IngestRunStatus.ERROR, 0, 0, 1, 0, "DB connection lost");
    }

    @Test
    void overrideProtectedVenueReturningFalseDoesNotIncrementGeocodedCount() {
        PendingVenue villarreal = new PendingVenue(
                "estadio de la cerámica|villarreal|spain", "Estadio de la Cerámica", "Villarreal", "Spain");
        GeocodeResult coords = new GeocodeResult(new GeoPoint(39.94, -0.10), GeocodePrecision.CITY);

        when(ingestRunRepository.start(IngestRunType.GEOCODE, TARGET)).thenReturn(runningRun(7L));
        when(catalogPort.findPendingVenues(10, 3)).thenReturn(List.of(villarreal));
        when(geocoderClient.geocode("Estadio de la Cerámica", "Villarreal", "Spain"))
                .thenReturn(Optional.of(coords));
        when(catalogPort.recordGeocodeSuccess(eq(villarreal.venueKey()), eq(coords), any(Instant.class)))
                .thenReturn(false);

        VenueGeocodingSummary summary = service.geocodePendingVenues(10, 3);

        assertThat(summary).isEqualTo(new VenueGeocodingSummary(1, 0));
        verify(ingestRunRepository).finish(7L, IngestRunStatus.OK, 0, 0, 0, 0, null);
    }

    private static IngestRun runningRun(long id) {
        return new IngestRun(
                id,
                IngestRunType.GEOCODE,
                TARGET,
                Instant.parse("2026-03-01T12:00:00Z"),
                null,
                IngestRunStatus.RUNNING,
                0,
                0,
                0,
                0,
                null);
    }
}
