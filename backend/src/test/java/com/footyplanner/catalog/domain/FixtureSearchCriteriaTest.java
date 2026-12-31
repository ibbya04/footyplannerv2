package com.footyplanner.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FixtureSearchCriteriaTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 8, 15);

    @Test
    void appliesDefaultsWhenOptionalParamsOmitted() {
        FixtureSearchCriteria criteria =
                FixtureSearchCriteria.of(null, null, null, null, "   ", null, null, null, TODAY);

        assertThat(criteria.from()).isEqualTo(LocalDate.of(2026, 8, 15));
        assertThat(criteria.to()).isEqualTo(LocalDate.of(2026, 8, 29));
        assertThat(criteria.fromInclusive()).isEqualTo(Instant.parse("2026-08-15T00:00:00Z"));
        assertThat(criteria.toExclusive()).isEqualTo(Instant.parse("2026-08-30T00:00:00Z"));
        assertThat(criteria.competitions()).isEmpty();
        assertThat(criteria.statuses()).isEmpty();
        assertThat(criteria.query()).isNull();
        assertThat(criteria.sort()).isEqualTo(FixtureSort.KICKOFF_ASC);
        assertThat(criteria.page()).isEqualTo(0);
        assertThat(criteria.size()).isEqualTo(50);
        assertThat(criteria.offset()).isEqualTo(0L);
    }

    @Test
    void derivesMissingDateBoundFromTheOtherBound() {
        FixtureSearchCriteria onlyFrom =
                FixtureSearchCriteria.of(LocalDate.of(2026, 9, 1), null, null, null, null, null, null, null, TODAY);
        assertThat(onlyFrom.from()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(onlyFrom.to()).isEqualTo(LocalDate.of(2026, 9, 15));

        FixtureSearchCriteria onlyTo =
                FixtureSearchCriteria.of(null, LocalDate.of(2026, 9, 20), null, null, null, null, null, null, TODAY);
        assertThat(onlyTo.from()).isEqualTo(LocalDate.of(2026, 9, 6));
        assertThat(onlyTo.to()).isEqualTo(LocalDate.of(2026, 9, 20));
    }

    @Test
    void allowsExact90DaySpanAndNormalizesFilters() {
        FixtureSearchCriteria criteria = FixtureSearchCriteria.of(
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 10, 30),
                List.of(" eng.1 ", "eng.1", "esp.1", " "),
                List.of("PRE", "in", "pre"),
                "  Arsenal  ",
                "KICKOFF_DESC",
                2,
                200,
                TODAY);

        assertThat(criteria.competitions()).containsExactly("eng.1", "esp.1");
        assertThat(criteria.statuses()).containsExactly(FixtureStatusState.PRE, FixtureStatusState.IN);
        assertThat(criteria.query()).isEqualTo("Arsenal");
        assertThat(criteria.sort()).isEqualTo(FixtureSort.KICKOFF_DESC);
        assertThat(criteria.offset()).isEqualTo(400L);
    }

    @Test
    void rejectsToBeforeFrom() {
        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        LocalDate.of(2026, 8, 20),
                        LocalDate.of(2026, 8, 15),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .satisfies(ex -> {
                    InvalidFixtureQueryException q = (InvalidFixtureQueryException) ex;
                    assertThat(q.violations()).hasSize(1);
                    assertThat(q.violations().getFirst().field()).isEqualTo("to");
                });
    }

    @Test
    void rejectsDateSpanOver90Days() {
        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        LocalDate.of(2026, 8, 1),
                        LocalDate.of(2026, 10, 31),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .hasMessageContaining("90 days");
    }

    @Test
    void collectsMultipleValidationViolations() {
        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        LocalDate.of(2026, 8, 20),
                        LocalDate.of(2026, 8, 15),
                        null,
                        List.of("bogus"),
                        null,
                        "random",
                        -1,
                        201,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .satisfies(ex -> {
                    InvalidFixtureQueryException q = (InvalidFixtureQueryException) ex;
                    assertThat(q.violations())
                            .extracting(InvalidFixtureQueryException.QueryViolation::field)
                            .containsExactlyInAnyOrder("to", "page", "size", "sort", "status");
                });
    }

    @Test
    void acceptsValidRadiusAndViewportTogetherWithDistanceSort() {
        FixtureSearchCriteria criteria = FixtureSearchCriteria.of(
                LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 8, 20),
                null,
                null,
                null,
                "distance_asc",
                0,
                25,
                51.5074,
                -0.1278,
                50.0,
                51.2,
                -0.5,
                51.8,
                0.3,
                TODAY);

        assertThat(criteria.radius()).isEqualTo(new RadiusFilter(51.5074, -0.1278, 50.0));
        assertThat(criteria.radius().radiusMeters()).isEqualTo(50_000.0);
        assertThat(criteria.viewport()).isEqualTo(new BoundingBox(51.2, -0.5, 51.8, 0.3));
        assertThat(criteria.sort()).isEqualTo(FixtureSort.DISTANCE_ASC);
        assertThat(criteria.hasSpatialFilter()).isTrue();
    }

    @Test
    void rejectsPartialRadiusParamsAndOutOfRangeRadiusBounds() {
        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null, null, null, null, null, null, null, null, 51.5, -0.1, null, null, null, null, null,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .hasMessageContaining("lat, lng, and radiusKm must all be provided together");

        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null, null, null, null, null, null, null, null, null, null, 25.0, null, null, null, null,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .hasMessageContaining("lat, lng, and radiusKm must all be provided together");

        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null, null, null, null, null, null, null, null, 91.0, -181.0, 501.0, null, null, null, null,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .satisfies(ex -> {
                    InvalidFixtureQueryException q = (InvalidFixtureQueryException) ex;
                    assertThat(q.violations())
                            .extracting(InvalidFixtureQueryException.QueryViolation::field)
                            .containsExactlyInAnyOrder("lat", "lng", "radiusKm");
                });

        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        Double.NaN,
                        0.0,
                        0.0,
                        null,
                        null,
                        null,
                        null,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .satisfies(ex -> {
                    InvalidFixtureQueryException q = (InvalidFixtureQueryException) ex;
                    assertThat(q.violations())
                            .extracting(InvalidFixtureQueryException.QueryViolation::field)
                            .containsExactlyInAnyOrder("lat", "radiusKm");
                });
    }

    @Test
    void rejectsPartialAndInvertedViewportParams() {
        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null, null, null, null, null, null, null, null, null, null, null, 51.2, -0.5, 51.8, null,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .hasMessageContaining("minLat, minLng, maxLat, and maxLng must all be provided together");

        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null, null, null, null, null, null, null, null, null, null, null, 52.0, 1.0, 51.0, -1.0, TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .satisfies(ex -> {
                    InvalidFixtureQueryException q = (InvalidFixtureQueryException) ex;
                    assertThat(q.violations())
                            .extracting(InvalidFixtureQueryException.QueryViolation::field)
                            .containsExactlyInAnyOrder("maxLat", "maxLng");
                });

        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null, null, null, null, null, null, null, null, null, null, null, -95.0, -200.0, 95.0, 200.0,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .satisfies(ex -> {
                    InvalidFixtureQueryException q = (InvalidFixtureQueryException) ex;
                    assertThat(q.violations())
                            .extracting(InvalidFixtureQueryException.QueryViolation::field)
                            .containsExactlyInAnyOrder("minLat", "maxLat", "minLng", "maxLng");
                });
    }

    @Test
    void rejectsDistanceSortWithoutRadiusParams() {
        assertThatThrownBy(() -> FixtureSearchCriteria.of(
                        null,
                        null,
                        null,
                        null,
                        null,
                        "distance_asc",
                        null,
                        null,
                        null,
                        null,
                        null,
                        51.2,
                        -0.5,
                        51.8,
                        0.3,
                        TODAY))
                .isInstanceOf(InvalidFixtureQueryException.class)
                .satisfies(ex -> {
                    InvalidFixtureQueryException q = (InvalidFixtureQueryException) ex;
                    assertThat(q.violations()).hasSize(1);
                    assertThat(q.violations().getFirst().field()).isEqualTo("sort");
                    assertThat(q.violations().getFirst().message()).contains("requires lat, lng, and radiusKm");
                });
    }
}
