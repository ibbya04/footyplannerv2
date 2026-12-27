package com.footyplanner.catalog.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.PostgresTestcontainersConfig;
import com.footyplanner.catalog.api.CatalogEnrichmentApi;
import com.footyplanner.catalog.api.CatalogIngestionApi;
import com.footyplanner.catalog.api.CrestTargetTypeDto;
import com.footyplanner.catalog.api.PendingCrestDto;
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

    @Autowired
    private CatalogEnrichmentApi catalogEnrichmentApi;

    @Autowired
    private CatalogIngestionApi catalogIngestionApi;

    @Test
    void seedsCompetitionsAndVenueOverridesButLeavesVenuesEmpty() {
        List<Competition> competitions = competitionRepository.findAllActive();
        assertThat(competitions).hasSize(26);
        assertThat(competitions.getFirst().slug()).isEqualTo("uefa.champions");
        assertThat(competitions.getLast().slug()).isEqualTo("gre.1");

        Competition premierLeague = competitionRepository.findBySlug("eng.1").orElseThrow();
        assertThat(premierLeague.name()).isEqualTo("Premier League");
        assertThat(premierLeague.tbcTv()).isTrue();
        assertThat(premierLeague.crestAttempts()).isZero();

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

    @Test
    void findPendingGeocodeOrdersByAttemptsAndExcludesGeocodedOrExhausted() {
        venueRepository.upsert(new Venue(
                "already geocoded|london|england",
                "Already Geocoded",
                "London",
                "England",
                51.55,
                -0.11,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.now(),
                null));
        venueRepository.upsert(new Venue(
                "exhausted ground|london|england",
                "Exhausted Ground",
                "London",
                "England",
                null,
                null,
                null,
                null,
                3,
                Instant.now(),
                null));
        venueRepository.upsert(new Venue(
                "retried once|london|england",
                "Retried Once",
                "London",
                "England",
                null,
                null,
                null,
                null,
                1,
                Instant.now(),
                null));
        venueRepository.upsert(new Venue(
                "brand new|london|england", "Brand New", "London", "England", null, null, null, null, 0, null, null));

        assertThat(venueRepository.findPendingGeocode(10, 3))
                .extracting(Venue::venueKey)
                .containsExactly("brand new|london|england", "retried once|london|england");

        assertThat(venueRepository.findPendingGeocode(1, 3))
                .extracting(Venue::venueKey)
                .containsExactly("brand new|london|england");
    }

    @Test
    void recordGeocodeSuccessPopulatesPostgisLocationAndNeverOverwritesOverride() {
        // Ungeocoded venue gets Photon coords and becomes searchable via PostGIS ST_DWithin
        String emiratesKey = "emirates stadium|london|england";
        venueRepository.upsert(
                new Venue(emiratesKey, "Emirates Stadium", "London", "England", null, null, null, null, 0, null, null));

        Instant geocodedAt = Instant.parse("2026-11-01T12:00:00Z");
        boolean updated = venueRepository.recordGeocodeSuccess(
                emiratesKey, 51.55504, -0.1084, VenuePrecision.STADIUM, geocodedAt);

        assertThat(updated).isTrue();
        Venue saved = venueRepository.findByVenueKey(emiratesKey).orElseThrow();
        assertThat(saved.lat()).isEqualTo(51.55504);
        assertThat(saved.lng()).isEqualTo(-0.1084);
        assertThat(saved.precision()).isEqualTo(VenuePrecision.STADIUM);
        assertThat(saved.source()).isEqualTo(VenueSource.PHOTON);
        assertThat(saved.geocodeAttempts()).isEqualTo(1);
        assertThat(saved.lastGeocodedAt()).isEqualTo(geocodedAt);
        assertThat(venueRepository.findWithinRadius(51.55504, -0.1084, 5_000))
                .extracting(Venue::venueKey)
                .contains(emiratesKey);

        // Overridden venue (seeded in V3) must never be overwritten by Photon
        String villarrealKey = "estadio de la cerámica|villarreal|spain";
        venueRepository.upsert(new Venue(
                villarrealKey, "Estadio de la Cerámica", "Villarreal", "Spain", null, null, null, null, 0, null, null));

        boolean overrideUpdated =
                venueRepository.recordGeocodeSuccess(villarrealKey, 10.0, 20.0, VenuePrecision.CITY, geocodedAt);

        assertThat(overrideUpdated).isFalse();
        Venue overridden = venueRepository.findByVenueKey(villarrealKey).orElseThrow();
        assertThat(overridden.lat()).isEqualTo(39.94417);
        assertThat(overridden.lng()).isEqualTo(-0.10361);
        assertThat(overridden.source()).isEqualTo(VenueSource.OVERRIDE);
    }

    @Test
    void recordGeocodeMissIncrementsAttemptsWithoutSettingCoordinates() {
        String key = "unknown park|nowhere|england";
        venueRepository.upsert(
                new Venue(key, "Unknown Park", "Nowhere", "England", null, null, null, null, 0, null, null));

        Instant attemptedAt = Instant.parse("2026-11-01T13:00:00Z");
        venueRepository.recordGeocodeMiss(key, attemptedAt);

        Venue updated = venueRepository.findByVenueKey(key).orElseThrow();
        assertThat(updated.hasCoordinates()).isFalse();
        assertThat(updated.geocodeAttempts()).isEqualTo(1);
        assertThat(updated.lastGeocodedAt()).isEqualTo(attemptedAt);
    }

    @Test
    void pendingCrestsPrioritizeCompetitionsBeforeTeamsAndTrackSuccessAndMiss() {
        competitionRepository.updateEspnLogoUrl("eng.1", "https://espn.test/eng1.png");
        competitionRepository.updateEspnLogoUrl("esp.1", "https://espn.test/esp1.png");

        teamRepository.upsert(new Team("359", "Arsenal", "Arsenal", "ARS", "https://espn.test/359.png", null, 0, null));
        teamRepository.upsert(
                new Team("364", "Liverpool", "Liverpool", "LIV", "https://espn.test/364.png", null, 1, null));
        teamRepository.upsert(
                new Team("382", "Man City", "Man City", "MCI", "https://espn.test/382.png", "teams/382.png", 1, null));
        teamRepository.upsert(
                new Team("399", "Exhausted FC", "Exhausted", "EXH", "https://espn.test/399.png", null, 3, null));
        teamRepository.upsert(new Team("400", "No Logo FC", "No Logo", "NLF", null, null, 0, null));

        // Limit 3: takes both pending competitions first, then 1 team (lowest attempts first: Arsenal before Liverpool)
        List<PendingCrestDto> batch = catalogEnrichmentApi.findPendingCrests(3, 3);
        assertThat(batch)
                .containsExactly(
                        new PendingCrestDto(CrestTargetTypeDto.COMPETITION, "eng.1", "https://espn.test/eng1.png"),
                        new PendingCrestDto(CrestTargetTypeDto.COMPETITION, "esp.1", "https://espn.test/esp1.png"),
                        new PendingCrestDto(CrestTargetTypeDto.TEAM, "359", "https://espn.test/359.png"));

        catalogEnrichmentApi.recordCrestSuccess(CrestTargetTypeDto.COMPETITION, "eng.1", "competitions/eng.1.png");
        catalogEnrichmentApi.recordCrestMiss(CrestTargetTypeDto.COMPETITION, "esp.1");
        catalogEnrichmentApi.recordCrestSuccess(CrestTargetTypeDto.TEAM, "359", "teams/359.png");
        catalogEnrichmentApi.recordCrestMiss(CrestTargetTypeDto.TEAM, "364");

        Competition eng1 = competitionRepository.findBySlug("eng.1").orElseThrow();
        assertThat(eng1.crestKey()).isEqualTo("competitions/eng.1.png");
        assertThat(eng1.crestAttempts()).isEqualTo(1);

        Competition esp1 = competitionRepository.findBySlug("esp.1").orElseThrow();
        assertThat(esp1.crestKey()).isNull();
        assertThat(esp1.crestAttempts()).isEqualTo(1);

        Team arsenal = teamRepository.findByEspnId("359").orElseThrow();
        assertThat(arsenal.crestKey()).isEqualTo("teams/359.png");
        assertThat(arsenal.crestAttempts()).isEqualTo(1);

        Team liverpool = teamRepository.findByEspnId("364").orElseThrow();
        assertThat(liverpool.crestKey()).isNull();
        assertThat(liverpool.crestAttempts()).isEqualTo(2);
    }

    @Test
    void findActiveAndLiveCompetitionSlugsFilterByActiveStatusAndKickoffWindow() {
        // Deactivate ita.1 to verify inactive competitions are excluded from both queries
        jdbcClient
                .sql("UPDATE catalog.competitions SET active = FALSE WHERE slug = 'ita.1'")
                .update();

        List<String> activeSlugs = catalogIngestionApi.findActiveCompetitionSlugs();
        assertThat(activeSlugs).hasSize(25).contains("eng.1", "esp.1").doesNotContain("ita.1");

        teamRepository.upsert(new Team("359", "Arsenal", "Arsenal", "ARS", null, null, 0, null));
        teamRepository.upsert(new Team("364", "Liverpool", "Liverpool", "LIV", null, null, 0, null));

        Instant asOf = Instant.parse("2026-12-26T15:00:00Z");

        // eng.1: IN progress (started 4h ago -> still inside 12h lookback, e.g. delayed/extra time)
        fixtureRepository.upsert(new Fixture(
                "800001",
                "eng.1",
                "359",
                "364",
                null,
                asOf.minusSeconds(4 * 3600),
                true,
                false,
                FixtureStatusState.IN,
                "STATUS_IN_PROGRESS",
                "118'",
                2,
                2,
                null,
                null,
                null));
        // eng.1: second live fixture (must deduplicate)
        fixtureRepository.upsert(new Fixture(
                "800002",
                "eng.1",
                "364",
                "359",
                null,
                asOf.plusSeconds(10 * 60),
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
        // esp.1: PRE inside [asOf - 3h, asOf + 15m]
        fixtureRepository.upsert(new Fixture(
                "800003",
                "esp.1",
                "359",
                "364",
                null,
                asOf.plusSeconds(15 * 60),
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
        // ger.1: PRE too far in future (+20m -> excluded)
        fixtureRepository.upsert(new Fixture(
                "800004",
                "ger.1",
                "359",
                "364",
                null,
                asOf.plusSeconds(20 * 60),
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
        // fra.1: POST (finished -> excluded)
        fixtureRepository.upsert(new Fixture(
                "800005",
                "fra.1",
                "359",
                "364",
                null,
                asOf.minusSeconds(2 * 3600),
                true,
                false,
                FixtureStatusState.POST,
                "STATUS_FULL_TIME",
                "FT",
                1,
                0,
                null,
                null,
                null));
        // ita.1: IN progress but competition is inactive -> excluded
        fixtureRepository.upsert(new Fixture(
                "800006",
                "ita.1",
                "359",
                "364",
                null,
                asOf.minusSeconds(30 * 60),
                true,
                false,
                FixtureStatusState.IN,
                "STATUS_IN_PROGRESS",
                "30'",
                0,
                0,
                null,
                null,
                null));

        assertThat(catalogIngestionApi.findLiveCompetitionSlugs(asOf)).containsExactly("eng.1", "esp.1");
    }
}
