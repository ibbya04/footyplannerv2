package com.footyplanner.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class CatalogDomainTest {

    @Test
    void venueAllowsBothCoordinatesPresentOrBothNull() {
        Venue validVenue = new Venue(
                "anfield|liv|eng",
                "Anfield",
                "Liverpool",
                "England",
                53.4309,
                -2.96097,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                0,
                Instant.now(),
                Instant.now());

        Venue ungeocodedVenue = new Venue(
                "goodison|liv|eng", "Goodison Park", "Liverpool", "England", null, null, null, null, 0, null, null);

        assertThat(validVenue.hasCoordinates()).isTrue();
        assertThat(ungeocodedVenue.hasCoordinates()).isFalse();
    }

    @Test
    void venueRejectsHalfNullOrOutOfRangeCoordinates() {
        // Half-null: only lat or only lng present
        assertThatThrownBy(() -> new Venue(
                        "goodison|liv|eng",
                        "Goodison Park",
                        "Liverpool",
                        "England",
                        53.43,
                        null,
                        null,
                        null,
                        0,
                        null,
                        null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lat and lng");

        assertThatThrownBy(() -> new Venue(
                        "goodison|liv|eng",
                        "Goodison Park",
                        "Liverpool",
                        "England",
                        null,
                        -2.96,
                        null,
                        null,
                        0,
                        null,
                        null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lat and lng");

        // Out-of-range latitude
        assertThatThrownBy(
                        () -> new Venue("bad|lat|high", "Bad", "City", "Country", 91.0, 0.0, null, null, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lat");

        assertThatThrownBy(
                        () -> new Venue("bad|lat|low", "Bad", "City", "Country", -91.0, 0.0, null, null, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lat");

        // Out-of-range longitude
        assertThatThrownBy(() ->
                        new Venue("bad|lng|high", "Bad", "City", "Country", 0.0, 181.0, null, null, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lng");

        assertThatThrownBy(() ->
                        new Venue("bad|lng|low", "Bad", "City", "Country", 0.0, -181.0, null, null, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lng");
    }

    @Test
    void venueOverrideRejectsInvalidBoundsAndNullFields() {
        VenueOverride valid = new VenueOverride(
                "estadio de la cerámica|villarreal|spain", 39.94417, -0.10361, VenuePrecision.STADIUM, "fix");
        assertThat(valid.venueKey()).isEqualTo("estadio de la cerámica|villarreal|spain");

        assertThatThrownBy(() -> new VenueOverride(null, 39.94, -0.10, VenuePrecision.STADIUM, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("venueKey");

        assertThatThrownBy(() -> new VenueOverride("key", 39.94, -0.10, null, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("precision");

        assertThatThrownBy(() -> new VenueOverride("key", 95.0, -0.10, VenuePrecision.STADIUM, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lat");

        assertThatThrownBy(() -> new VenueOverride("key", 39.94, -185.0, VenuePrecision.STADIUM, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lng");
    }

    @Test
    void boundingBoxAcceptsValidBoundsAndRejectsInvertedOrOutOfRange() {
        BoundingBox london = new BoundingBox(51.28, -0.51, 51.69, 0.33);
        assertThat(london.minLat()).isEqualTo(51.28);

        assertThatThrownBy(() -> new BoundingBox(52.0, -0.51, 51.0, 0.33))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("latitude");

        assertThatThrownBy(() -> new BoundingBox(51.28, 1.0, 51.69, -1.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("longitude");

        assertThatThrownBy(() -> new BoundingBox(-95.0, -0.51, 51.69, 0.33))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("latitude");

        assertThatThrownBy(() -> new BoundingBox(51.28, -0.51, 51.69, 185.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("longitude");
    }

    @Test
    void fixtureRequiresMandatoryFieldsAndAllowsNullOptionalFields() {
        Instant kickoff = Instant.parse("2026-11-07T15:00:00Z");

        Fixture upcoming = new Fixture(
                "700001",
                "eng.1",
                "359",
                "364",
                null,
                kickoff,
                true,
                false,
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null,
                null,
                null,
                null);
        assertThat(upcoming.espnId()).isEqualTo("700001");
        assertThat(upcoming.venueKey()).isNull();
        assertThat(upcoming.homeScore()).isNull();

        assertThatThrownBy(() -> new Fixture(
                        null,
                        "eng.1",
                        "359",
                        "364",
                        null,
                        kickoff,
                        true,
                        false,
                        FixtureStatusState.PRE,
                        "STATUS_SCHEDULED",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("espnId");

        assertThatThrownBy(() -> new Fixture(
                        "700001",
                        "eng.1",
                        "359",
                        "364",
                        null,
                        null,
                        true,
                        false,
                        FixtureStatusState.PRE,
                        "STATUS_SCHEDULED",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("kickoffAt");

        assertThatThrownBy(() -> new Fixture(
                        "700001",
                        "eng.1",
                        "359",
                        "364",
                        null,
                        kickoff,
                        true,
                        false,
                        null,
                        "STATUS_SCHEDULED",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("statusState");
    }

    @Test
    void enumsRoundTripDbValuesAndRejectUnknownStrings() {
        // VenuePrecision
        for (VenuePrecision precision : VenuePrecision.values()) {
            assertThat(VenuePrecision.fromDb(precision.dbValue())).isEqualTo(precision);
        }
        assertThat(VenuePrecision.fromDb(null)).isNull();
        assertThatThrownBy(() -> VenuePrecision.fromDb("village"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("village");

        // VenueSource
        for (VenueSource source : VenueSource.values()) {
            assertThat(VenueSource.fromDb(source.dbValue())).isEqualTo(source);
        }
        assertThat(VenueSource.fromDb(null)).isNull();
        assertThatThrownBy(() -> VenueSource.fromDb("manual"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("manual");

        // FixtureStatusState
        for (FixtureStatusState state : FixtureStatusState.values()) {
            assertThat(FixtureStatusState.fromDb(state.dbValue())).isEqualTo(state);
        }
        assertThatThrownBy(() -> FixtureStatusState.fromDb("cancelled"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cancelled");
    }
}
