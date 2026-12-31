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
}
