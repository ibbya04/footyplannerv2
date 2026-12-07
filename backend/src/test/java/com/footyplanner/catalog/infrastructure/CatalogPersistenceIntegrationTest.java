package com.footyplanner.catalog.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.PostgresTestcontainersConfig;
import com.footyplanner.catalog.domain.BoundingBox;
import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import com.footyplanner.catalog.domain.Fixture;
import com.footyplanner.catalog.domain.FixtureChange;
import com.footyplanner.catalog.domain.FixtureChangeRepository;
import com.footyplanner.catalog.domain.FixtureRepository;
import com.footyplanner.catalog.domain.FixtureStatusState;
import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.TeamRepository;
import com.footyplanner.catalog.domain.Venue;
import com.footyplanner.catalog.domain.VenueOverride;
import com.footyplanner.catalog.domain.VenueOverrideRepository;
import com.footyplanner.catalog.domain.VenuePrecision;
import com.footyplanner.catalog.domain.VenueRepository;
import com.footyplanner.catalog.domain.VenueSource;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

@Tag("integration")
@Import(PostgresTestcontainersConfig.class)
@SpringBootTest
@Transactional
class CatalogPersistenceIntegrationTest {

    @Autowired
    private CompetitionRepository competitionRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private VenueOverrideRepository venueOverrideRepository;

    @Autowired
    private FixtureRepository fixtureRepository;

    @Autowired
    private FixtureChangeRepository fixtureChangeRepository;

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void seedsCompetitionsAndVenueOverridesButLeavesVenuesEmpty() {
        List<Competition> competitions = competitionRepository.findAllActive();
        assertThat(competitions).hasSize(26);
        assertThat(competitions.getFirst().slug()).isEqualTo("uefa.champions");
        assertThat(competitions.getLast().slug()).isEqualTo("gre.1");

        Competition premierLeague = competitionRepository.findBySlug("eng.1").orElseThrow();
        assertThat(premierLeague.name()).isEqualTo("Premier League");
        assertThat(premierLeague.tbcTv()).isTrue();

        List<VenueOverride> overrides = venueOverrideRepository.findAll();
        assertThat(overrides).hasSize(54);
        assertThat(venueOverrideRepository.findByVenueKey("estadio de la cerámica|villarreal|spain"))
                .isPresent();

        long venueCount = jdbcClient
                .sql("SELECT count(*) FROM catalog.venues")
                .query(Long.class)
                .single();
        assertThat(venueCount).isZero();
    }

    @Test
    void venueUpsertMaterializesSeededOverrideAndPreservesPhotonCoordsOnNullRefresh() {
        // Villarreal is seeded in V3 with override (39.94417, -0.10361, stadium)
        String villarrealKey = "estadio de la cerámica|villarreal|spain";
        Venue savedOverride = venueRepository.upsert(new Venue(
                villarrealKey,
                "Estadio de la Cerámica",
                "Villarreal",
                "Spain",
                38.72584,
                -7.21438,
                VenuePrecision.CITY,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-11-01T10:00:00Z"),
                null));

        assertThat(savedOverride.lat()).isEqualTo(39.94417);
        assertThat(savedOverride.lng()).isEqualTo(-0.10361);
        assertThat(savedOverride.precision()).isEqualTo(VenuePrecision.STADIUM);
        assertThat(savedOverride.source()).isEqualTo(VenueSource.OVERRIDE);

        // Non-overridden venue: Photon coords must survive a later null-coord ESPN metadata refresh
        String emiratesKey = "emirates stadium|london|england";
        venueRepository.upsert(new Venue(
                emiratesKey,
                "Emirates Stadium",
                "London",
                "England",
                51.55504,
                -0.1084,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-11-01T10:00:00Z"),
                null));

        Venue refreshed = venueRepository.upsert(
                new Venue(emiratesKey, "Emirates Stadium", "London", "England", null, null, null, null, 0, null, null));

        assertThat(refreshed.lat()).isEqualTo(51.55504);
        assertThat(refreshed.lng()).isEqualTo(-0.1084);
        assertThat(refreshed.precision()).isEqualTo(VenuePrecision.STADIUM);
        assertThat(refreshed.source()).isEqualTo(VenueSource.PHOTON);
        assertThat(refreshed.geocodeAttempts()).isEqualTo(1);
    }

    @Test
    void venueOverrideUpsertImmediatelyUpdatesExistingVenue() {
        String key = "test ground|london|england";
        venueRepository.upsert(new Venue(
                key,
                "Test Ground",
                "London",
                "England",
                51.50,
                -0.10,
                VenuePrecision.CITY,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-11-01T10:00:00Z"),
                null));

        venueOverrideRepository.upsert(
                new VenueOverride(key, 51.55, -0.11, VenuePrecision.STADIUM, "Pinned to exact stadium"));

        Venue updated = venueRepository.findByVenueKey(key).orElseThrow();
        assertThat(updated.lat()).isEqualTo(51.55);
        assertThat(updated.lng()).isEqualTo(-0.11);
        assertThat(updated.precision()).isEqualTo(VenuePrecision.STADIUM);
        assertThat(updated.source()).isEqualTo(VenueSource.OVERRIDE);
    }

    @Test
    void venueSpatialQueriesUseRealPostgisRadiusAndViewport() {
        venueRepository.upsert(new Venue(
                "emirates stadium|london|england",
                "Emirates Stadium",
                "London",
                "England",
                51.55504,
                -0.1084,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.now(),
                null));
        venueRepository.upsert(new Venue(
                "craven cottage|london|england",
                "Craven Cottage",
                "London",
                "England",
                51.47492,
                -0.22174,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.now(),
                null));
        venueRepository.upsert(new Venue(
                "anfield|liverpool|england",
                "Anfield",
                "Liverpool",
                "England",
                53.4309,
                -2.96097,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.now(),
                null));
        venueRepository.upsert(new Venue(
                "tbc ground|nowhere|england", "TBC Ground", null, "England", null, null, null, null, 0, null, null));

        // 20 km around Emirates: Emirates (0 m) then Craven Cottage (~11.9 km); excludes Anfield (~285 km) & ungeocoded
        assertThat(venueRepository.findWithinRadius(51.55504, -0.1084, 20_000))
                .extracting(Venue::venueKey)
                .containsExactly("emirates stadium|london|england", "craven cottage|london|england");

        // Greater London viewport box
        BoundingBox londonBox = new BoundingBox(51.28, -0.51, 51.69, 0.33);
        assertThat(venueRepository.findWithinViewport(londonBox))
                .extracting(Venue::venueKey)
                .containsExactly("craven cottage|london|england", "emirates stadium|london|england");
    }

    @Test
    void fixturesAndChangesSupportSpatialSearchAndAppendOnlyLog() {
        teamRepository.upsert(new Team("359", "Arsenal", "Arsenal", "ARS", null, null, 0, null));
        teamRepository.upsert(new Team("364", "Liverpool", "Liverpool", "LIV", null, null, 0, null));

        venueRepository.upsert(new Venue(
                "emirates stadium|london|england",
                "Emirates Stadium",
                "London",
                "England",
                51.55504,
                -0.1084,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.now(),
                null));
        venueRepository.upsert(new Venue(
                "anfield|liverpool|england",
                "Anfield",
                "Liverpool",
                "England",
                53.4309,
                -2.96097,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.now(),
                null));

        Instant nov7 = Instant.parse("2026-11-07T15:00:00Z");
        Instant nov14 = Instant.parse("2026-11-14T15:00:00Z");

        fixtureRepository.upsert(new Fixture(
                "700001",
                "eng.1",
                "359",
                "364",
                "emirates stadium|london|england",
                nov7,
                true,
                false,
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null,
                null,
                null,
                null));
        fixtureRepository.upsert(new Fixture(
                "700002",
                "eng.1",
                "364",
                "359",
                "anfield|liverpool|england",
                nov7,
                true,
                false,
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null,
                null,
                null,
                null));
        fixtureRepository.upsert(new Fixture(
                "700003",
                "eng.1",
                "359",
                "364",
                "emirates stadium|london|england",
                nov14,
                true,
                false,
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null,
                null,
                null,
                null));

        Instant from = Instant.parse("2026-11-06T00:00:00Z");
        Instant to = Instant.parse("2026-11-09T00:00:00Z");

        // Spatial + time window filter: only Nov 7 Emirates fixture matches London radius & viewport
        assertThat(fixtureRepository.findWithinRadius(51.55504, -0.1084, 20_000, from, to))
                .extracting(Fixture::espnId)
                .containsExactly("700001");

        BoundingBox londonBox = new BoundingBox(51.28, -0.51, 51.69, 0.33);
        assertThat(fixtureRepository.findWithinViewport(londonBox, from, to))
                .extracting(Fixture::espnId)
                .containsExactly("700001");

        // Append-only fixture_changes log
        FixtureChange first = fixtureChangeRepository.append(
                "700001", "kickoff_moved", "2026-11-07T15:00:00Z", "2026-11-07T17:30:00Z");
        FixtureChange second = fixtureChangeRepository.append("700001", "time_confirmed", "false", "true");

        assertThat(first.id()).isGreaterThan(0L);
        assertThat(first.detectedAt()).isNotNull();
        assertThat(fixtureChangeRepository.findByFixtureEspnId("700001"))
                .extracting(FixtureChange::id)
                .containsExactly(second.id(), first.id());
    }

    @Test
    void fixtureRejectsUnknownCompetitionForeignKey() {
        teamRepository.upsert(new Team("359", "Arsenal", "Arsenal", "ARS", null, null, 0, null));
        teamRepository.upsert(new Team("364", "Liverpool", "Liverpool", "LIV", null, null, 0, null));

        Fixture badFixture = new Fixture(
                "700999",
                "nonexistent.league",
                "359",
                "364",
                null,
                Instant.parse("2026-11-07T15:00:00Z"),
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

        assertThatThrownBy(() -> fixtureRepository.upsert(badFixture))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
