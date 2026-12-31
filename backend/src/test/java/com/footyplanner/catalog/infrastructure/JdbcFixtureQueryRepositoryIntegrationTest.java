package com.footyplanner.catalog.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.footyplanner.PostgresTestcontainersConfig;
import com.footyplanner.catalog.domain.BoundingBox;
import com.footyplanner.catalog.domain.CatalogStatusRepository;
import com.footyplanner.catalog.domain.CatalogStatusSummary;
import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import com.footyplanner.catalog.domain.Fixture;
import com.footyplanner.catalog.domain.FixtureQueryRepository;
import com.footyplanner.catalog.domain.FixtureRepository;
import com.footyplanner.catalog.domain.FixtureSearchCriteria;
import com.footyplanner.catalog.domain.FixtureSort;
import com.footyplanner.catalog.domain.FixtureStatusState;
import com.footyplanner.catalog.domain.FixtureView;
import com.footyplanner.catalog.domain.PageResult;
import com.footyplanner.catalog.domain.RadiusFilter;
import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.TeamRepository;
import com.footyplanner.catalog.domain.Venue;
import com.footyplanner.catalog.domain.VenuePrecision;
import com.footyplanner.catalog.domain.VenueRepository;
import com.footyplanner.catalog.domain.VenueSource;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

@Tag("integration")
@Import(PostgresTestcontainersConfig.class)
@SpringBootTest
@Transactional
class JdbcFixtureQueryRepositoryIntegrationTest {

    @Autowired
    private FixtureQueryRepository fixtureQueryRepository;

    @Autowired
    private CatalogStatusRepository catalogStatusRepository;

    @Autowired
    private CompetitionRepository competitionRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private FixtureRepository fixtureRepository;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void seedTeamsAndVenues() {
        teamRepository.upsert(
                new Team("t-ars", "Arsenal", "Arsenal", "ARS", "https://espn/ars.png", "teams/ars.png", 1, null));
        teamRepository.upsert(new Team("t-che", "Chelsea", "Chelsea", "CHE", "https://espn/che.png", null, 0, null));
        teamRepository.upsert(
                new Team("t-rma", "Real Madrid", "Real Madrid", "RMA", "https://espn/rma.png", null, 0, null));
        teamRepository.upsert(new Team("t-fcb", "Barcelona", "Barça", "BAR", "https://espn/fcb.png", null, 0, null));

        venueRepository.upsert(new Venue(
                "emirates stadium|london|england",
                "Emirates Stadium",
                "London",
                "England",
                51.5549,
                -0.1084,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-08-01T00:00:00Z"),
                null));
        venueRepository.upsert(new Venue(
                "santiago bernabeu|madrid|spain",
                "Santiago Bernabeu",
                "Madrid",
                "Spain",
                40.4530,
                -3.6883,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-08-01T00:00:00Z"),
                null));
    }

    @Test
    void halfOpenUtcDateBoundsIncludeExactStartAndLateToDayButExcludeNextDayMidnight() {
        insertFixture(
                "f-before",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-14T23:59:59Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-start",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T00:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-late",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T23:59:59.999Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-next-day",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-16T00:00:00Z"),
                FixtureStatusState.PRE);

        FixtureSearchCriteria criteria = new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                null,
                FixtureSort.KICKOFF_ASC,
                0,
                50);

        PageResult<FixtureView> result = fixtureQueryRepository.search(criteria);

        assertThat(result.items()).extracting(FixtureView::id).containsExactly("f-start", "f-late");
        assertThat(result.totalElements()).isEqualTo(2);
    }

    @Test
    void leftJoinPreservesFixturesWithNullVenue() {
        insertFixture(
                "f-no-venue",
                "eng.1",
                "t-ars",
                "t-che",
                null,
                Instant.parse("2026-08-15T15:00:00Z"),
                FixtureStatusState.PRE);

        FixtureSearchCriteria criteria = new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                null,
                FixtureSort.KICKOFF_ASC,
                0,
                50);

        PageResult<FixtureView> result = fixtureQueryRepository.search(criteria);

        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().id()).isEqualTo("f-no-venue");
        assertThat(result.items().getFirst().venue()).isNull();
    }

    @Test
    void filtersByCompetitionsStatusesAndCaseInsensitiveQueryWithEscapedWildcards() {
        insertFixture(
                "f-eng-pre",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T14:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-esp-in",
                "esp.1",
                "t-rma",
                "t-fcb",
                "santiago bernabeu|madrid|spain",
                Instant.parse("2026-08-15T19:00:00Z"),
                FixtureStatusState.IN);
        insertFixture(
                "f-esp-post",
                "esp.1",
                "t-fcb",
                "t-rma",
                "santiago bernabeu|madrid|spain",
                Instant.parse("2026-08-15T21:00:00Z"),
                FixtureStatusState.POST);

        // Multi competition + multi status
        PageResult<FixtureView> filtered = fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of("eng.1", "esp.1"),
                List.of(FixtureStatusState.PRE, FixtureStatusState.IN),
                null,
                FixtureSort.KICKOFF_ASC,
                0,
                50));
        assertThat(filtered.items()).extracting(FixtureView::id).containsExactly("f-eng-pre", "f-esp-in");

        // Case-insensitive search matching venue city
        PageResult<FixtureView> byCity = fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                "mAdRiD",
                FixtureSort.KICKOFF_ASC,
                0,
                50));
        assertThat(byCity.items()).extracting(FixtureView::id).containsExactly("f-esp-in", "f-esp-post");

        // Case-insensitive search matching away team short_name
        PageResult<FixtureView> byAwayShort = fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                "barça",
                FixtureSort.KICKOFF_ASC,
                0,
                50));
        assertThat(byAwayShort.items()).extracting(FixtureView::id).containsExactly("f-esp-in", "f-esp-post");

        // SQL LIKE wildcards '%' and '_' must be escaped and NOT match all rows
        PageResult<FixtureView> percentSearch = fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                "%",
                FixtureSort.KICKOFF_ASC,
                0,
                50));
        assertThat(percentSearch.items()).isEmpty();
        assertThat(percentSearch.totalElements()).isZero();

        PageResult<FixtureView> underscoreSearch = fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                "_",
                FixtureSort.KICKOFF_ASC,
                0,
                50));
        assertThat(underscoreSearch.items()).isEmpty();
    }

    @Test
    void breaksKickoffTiesDeterministicallyAndPaginatesIncludingOutOfRangePages() {
        Instant sameKickoff = Instant.parse("2026-08-15T15:00:00Z");
        insertFixture(
                "f-03",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                sameKickoff,
                FixtureStatusState.PRE);
        insertFixture(
                "f-01",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                sameKickoff,
                FixtureStatusState.PRE);
        insertFixture(
                "f-02",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                sameKickoff,
                FixtureStatusState.PRE);
        insertFixture(
                "f-04",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T17:30:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-05",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T20:00:00Z"),
                FixtureStatusState.PRE);

        PageResult<FixtureView> p0 = searchPage(FixtureSort.KICKOFF_ASC, 0, 2);
        PageResult<FixtureView> p1 = searchPage(FixtureSort.KICKOFF_ASC, 1, 2);
        PageResult<FixtureView> p2 = searchPage(FixtureSort.KICKOFF_ASC, 2, 2);
        PageResult<FixtureView> outOfRange = searchPage(FixtureSort.KICKOFF_ASC, 99, 2);

        assertThat(p0.items()).extracting(FixtureView::id).containsExactly("f-01", "f-02");
        assertThat(p1.items()).extracting(FixtureView::id).containsExactly("f-03", "f-04");
        assertThat(p2.items()).extracting(FixtureView::id).containsExactly("f-05");
        assertThat(p0.totalElements()).isEqualTo(5);
        assertThat(p0.totalPages()).isEqualTo(3);

        // Out-of-range page still reports true totalElements & totalPages via 2-query COUNT(*)
        assertThat(outOfRange.items()).isEmpty();
        assertThat(outOfRange.totalElements()).isEqualTo(5);
        assertThat(outOfRange.totalPages()).isEqualTo(3);

        // KICKOFF_DESC still breaks ties by espn_id ASC
        PageResult<FixtureView> descAll = searchPage(FixtureSort.KICKOFF_DESC, 0, 10);
        assertThat(descAll.items()).extracting(FixtureView::id).containsExactly("f-05", "f-04", "f-01", "f-02", "f-03");
    }

    @Test
    void findByIdReturnsJoinedProjectionOrEmptyAndCompetitionsExcludeInactive() {
        insertFixture(
                "f-single",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T15:00:00Z"),
                FixtureStatusState.PRE);

        FixtureView found = fixtureQueryRepository.findById("f-single").orElseThrow();
        assertThat(found.home().name()).isEqualTo("Arsenal");
        assertThat(found.home().crestKey()).isEqualTo("teams/ars.png");
        assertThat(found.away().name()).isEqualTo("Chelsea");
        assertThat(found.venue().name()).isEqualTo("Emirates Stadium");

        assertThat(fixtureQueryRepository.findById("non-existent")).isEmpty();

        // Mark one competition inactive and verify findAllActive excludes it and preserves sort_order
        jdbcClient
                .sql("UPDATE catalog.competitions SET active = FALSE WHERE slug = 'gre.1'")
                .update();
        List<Competition> active = competitionRepository.findAllActive();
        assertThat(active).hasSize(25);
        assertThat(active).extracting(Competition::slug).doesNotContain("gre.1");
        assertThat(active).isSortedAccordingTo((a, b) -> Integer.compare(a.sortOrder(), b.sortOrder()));
    }

    @Test
    void radiusSearchFiltersWithPostGisComputesRoundedDistanceAndSortsWithDeterministicTieBreakers() {
        // Stamf Bridge (~6.1 km from Central London 51.5074, -0.1278)
        // Emirates (~5.4 km from Central London)
        // Amex Brighton (~72.4 km from Central London — outside 25 km radius)
        // Un-geocoded venue (lat/lng null — excluded by spatial filter)
        venueRepository.upsert(new Venue(
                "stamford bridge|london|england",
                "Stamford Bridge",
                "London",
                "England",
                51.4817,
                -0.1910,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-08-01T00:00:00Z"),
                null));
        venueRepository.upsert(new Venue(
                "amex stadium|brighton|england",
                "Amex Stadium",
                "Brighton",
                "England",
                50.8616,
                -0.0837,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-08-01T00:00:00Z"),
                null));
        venueRepository.upsert(new Venue(
                "unknown ground|london|england",
                "Unknown Ground",
                "London",
                "England",
                null,
                null,
                null,
                null,
                0,
                null,
                null));

        // Two fixtures at Emirates (same exact distance) to verify kickoff + espn_id tie-breakers
        insertFixture(
                "f-emirates-late",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T18:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-emirates-early-b",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T14:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-emirates-early-a",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T14:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-stamford",
                "eng.1",
                "t-che",
                "t-ars",
                "stamford bridge|london|england",
                Instant.parse("2026-08-15T12:30:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-brighton",
                "eng.1",
                "t-che",
                "t-ars",
                "amex stadium|brighton|england",
                Instant.parse("2026-08-15T15:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-ungeocoded",
                "eng.1",
                "t-ars",
                "t-che",
                "unknown ground|london|england",
                Instant.parse("2026-08-15T15:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-null-venue",
                "eng.1",
                "t-ars",
                "t-che",
                null,
                Instant.parse("2026-08-15T15:00:00Z"),
                FixtureStatusState.PRE);

        FixtureSearchCriteria criteria = new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                null,
                FixtureSort.DISTANCE_ASC,
                0,
                50,
                new RadiusFilter(51.5074, -0.1278, 25.0),
                null);

        PageResult<FixtureView> result = fixtureQueryRepository.search(criteria);

        assertThat(result.totalElements()).isEqualTo(4);
        // Stamford Bridge (~5.2 km) is closer to Central London than Emirates Stadium (~5.5 km);
        // the three Emirates fixtures tie on exact distance and break ties by kickoff_at ASC, espn_id ASC.
        assertThat(result.items())
                .extracting(FixtureView::id)
                .containsExactly("f-stamford", "f-emirates-early-a", "f-emirates-early-b", "f-emirates-late");

        assertThat(result.items().get(0).distanceKm()).isEqualTo(5.2);
        assertThat(result.items().get(1).distanceKm()).isEqualTo(5.5);
        assertThat(result.items().get(0).distanceKm())
                .isLessThan(result.items().get(1).distanceKm());

        // Non-spatial findById leaves distanceKm null
        assertThat(fixtureQueryRepository.findById("f-stamford").orElseThrow().distanceKm())
                .isNull();
    }

    @Test
    void viewportSearchAndCombinedSpatialFiltersMaintainAccurateCountAndNullDistanceWhenViewportOnly() {
        venueRepository.upsert(new Venue(
                "stamford bridge|london|england",
                "Stamford Bridge",
                "London",
                "England",
                51.4817,
                -0.1910,
                VenuePrecision.STADIUM,
                VenueSource.PHOTON,
                1,
                Instant.parse("2026-08-01T00:00:00Z"),
                null));

        insertFixture(
                "f-emirates",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T15:00:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-stamford",
                "eng.1",
                "t-che",
                "t-ars",
                "stamford bridge|london|england",
                Instant.parse("2026-08-15T17:30:00Z"),
                FixtureStatusState.PRE);
        insertFixture(
                "f-madrid",
                "esp.1",
                "t-rma",
                "t-fcb",
                "santiago bernabeu|madrid|spain",
                Instant.parse("2026-08-15T20:00:00Z"),
                FixtureStatusState.PRE);

        // Viewport-only around Greater London
        BoundingBox londonBox = new BoundingBox(51.3, -0.4, 51.7, 0.2);
        PageResult<FixtureView> viewportOnly = fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of(),
                List.of(),
                null,
                FixtureSort.KICKOFF_ASC,
                0,
                1,
                null,
                londonBox));

        assertThat(viewportOnly.totalElements()).isEqualTo(2);
        assertThat(viewportOnly.totalPages()).isEqualTo(2);
        assertThat(viewportOnly.items()).extracting(FixtureView::id).containsExactly("f-emirates");
        assertThat(viewportOnly.items().getFirst().distanceKm()).isNull();

        // Combined radius (25 km of Central London) + tight viewport around North London only (Emirates)
        BoundingBox northLondonOnly = new BoundingBox(51.52, -0.15, 51.60, -0.05);
        PageResult<FixtureView> combined = fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 15),
                List.of("eng.1"),
                List.of(FixtureStatusState.PRE),
                "Arsenal",
                FixtureSort.DISTANCE_ASC,
                0,
                10,
                new RadiusFilter(51.5074, -0.1278, 25.0),
                northLondonOnly));

        assertThat(combined.totalElements()).isEqualTo(1);
        assertThat(combined.items()).extracting(FixtureView::id).containsExactly("f-emirates");
        assertThat(combined.items().getFirst().distanceKm()).isNotNull();
    }

    @Test
    void catalogStatusRepositoryCountsActiveCompetitionsFixturesGeocodedVenuesAndSyncedCrests() {
        venueRepository.upsert(new Venue(
                "ungeocoded|paris|france", "Ungeocoded", "Paris", "France", null, null, null, null, 0, null, null));
        insertFixture(
                "f-status-1",
                "eng.1",
                "t-ars",
                "t-che",
                "emirates stadium|london|england",
                Instant.parse("2026-08-15T15:00:00Z"),
                FixtureStatusState.PRE);
        jdbcClient
                .sql("UPDATE catalog.competitions SET active = FALSE WHERE slug = 'gre.1'")
                .update();

        CatalogStatusSummary summary = catalogStatusRepository.getSummary();

        assertThat(summary.activeCompetitions()).isEqualTo(25);
        assertThat(summary.fixtures()).isEqualTo(1);
        assertThat(summary.venuesTotal()).isEqualTo(3);
        assertThat(summary.venuesGeocoded()).isEqualTo(2);
        assertThat(summary.teamsTotal()).isEqualTo(4);
        assertThat(summary.teamsWithCrest()).isEqualTo(1);
    }

    private PageResult<FixtureView> searchPage(FixtureSort sort, int page, int size) {
        return fixtureQueryRepository.search(new FixtureSearchCriteria(
                LocalDate.of(2026, 8, 15), LocalDate.of(2026, 8, 15), List.of(), List.of(), null, sort, page, size));
    }

    private void insertFixture(
            String id,
            String comp,
            String homeId,
            String awayId,
            String venueKey,
            Instant kickoff,
            FixtureStatusState status) {
        fixtureRepository.upsert(new Fixture(
                id,
                comp,
                homeId,
                awayId,
                venueKey,
                kickoff,
                true,
                false,
                status,
                "STATUS_SCHEDULED",
                null,
                null,
                null,
                "https://espn/" + id,
                Instant.parse("2026-08-10T00:00:00Z"),
                null));
    }
}
