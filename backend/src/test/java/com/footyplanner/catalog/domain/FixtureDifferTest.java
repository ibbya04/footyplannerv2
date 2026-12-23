package com.footyplanner.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.catalog.domain.FixtureDiffer.DetectedChange;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class FixtureDifferTest {

    private static final Instant KICKOFF_SAT = Instant.parse("2026-03-14T15:00:00Z");
    private static final Instant KICKOFF_SUN = Instant.parse("2026-03-15T16:30:00Z");

    @Test
    void returnsEmptyListWhenExistingFixtureIsNull() {
        Fixture incoming = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);

        assertThat(FixtureDiffer.diff(null, incoming)).isEmpty();
    }

    @Test
    void rejectsNullIncomingOrMismatchedEspnIds() {
        Fixture existing = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);
        Fixture other = fixture(
                "700002",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);

        assertThatThrownBy(() -> FixtureDiffer.diff(existing, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> FixtureDiffer.diff(existing, other))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("700001");
    }

    @Test
    void returnsEmptyListWhenNothingTravelRelevantChanged() {
        Fixture existing = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);
        Fixture incoming = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.IN,
                "STATUS_IN_PROGRESS",
                "42'",
                1,
                0);

        assertThat(FixtureDiffer.diff(existing, incoming)).isEmpty();
    }

    @Test
    void ignoresRoutineMatchdayStatusProgressions() {
        Fixture inProgress = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.IN,
                "STATUS_FIRST_HALF",
                "35'",
                1,
                0);
        Fixture halftime = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.IN,
                "STATUS_HALFTIME",
                "HT",
                1,
                0);
        Fixture fullTime = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.POST,
                "STATUS_FULL_TIME",
                "FT",
                2,
                1);

        assertThat(FixtureDiffer.diff(inProgress, halftime)).isEmpty();
        assertThat(FixtureDiffer.diff(halftime, fullTime)).isEmpty();
    }

    @Test
    void detectsKickoffMoved() {
        Fixture existing = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);
        Fixture incoming = fixture(
                "700001",
                KICKOFF_SUN,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);

        assertThat(FixtureDiffer.diff(existing, incoming))
                .containsExactly(new DetectedChange(
                        FixtureChangeType.KICKOFF_MOVED, KICKOFF_SAT.toString(), KICKOFF_SUN.toString()));
    }

    @Test
    void detectsTimeConfirmedOnlyWhenMovingFromUnconfirmedToConfirmed() {
        Fixture tbc = fixture(
                "700001",
                KICKOFF_SAT,
                false,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);
        Fixture confirmed = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);

        assertThat(FixtureDiffer.diff(tbc, confirmed))
                .containsExactly(new DetectedChange(FixtureChangeType.TIME_CONFIRMED, "false", "true"));
        assertThat(FixtureDiffer.diff(confirmed, tbc)).isEmpty();
    }

    @Test
    void detectsVenueChangedIncludingFromNullToConfirmed() {
        Fixture tbdVenue = fixture(
                "700001", KICKOFF_SAT, true, null, FixtureStatusState.PRE, "STATUS_SCHEDULED", null, null, null);
        Fixture wembley = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "wembley stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);
        Fixture emirates = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);

        assertThat(FixtureDiffer.diff(tbdVenue, wembley))
                .containsExactly(
                        new DetectedChange(FixtureChangeType.VENUE_CHANGED, null, "wembley stadium|london|england"));
        assertThat(FixtureDiffer.diff(wembley, emirates))
                .containsExactly(new DetectedChange(
                        FixtureChangeType.VENUE_CHANGED,
                        "wembley stadium|london|england",
                        "emirates stadium|london|england"));
    }

    @Test
    void detectsDisruptionStatusChangesInBothDirections() {
        Fixture scheduled = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);
        Fixture postponed = fixture(
                "700001",
                KICKOFF_SAT,
                true,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_POSTPONED",
                "Postponed",
                null,
                null);

        assertThat(FixtureDiffer.diff(scheduled, postponed))
                .containsExactly(
                        new DetectedChange(FixtureChangeType.STATUS_CHANGED, "STATUS_SCHEDULED", "STATUS_POSTPONED"));
        assertThat(FixtureDiffer.diff(postponed, scheduled))
                .containsExactly(
                        new DetectedChange(FixtureChangeType.STATUS_CHANGED, "STATUS_POSTPONED", "STATUS_SCHEDULED"));
    }

    @Test
    void detectsMultipleChangesInSingleDiff() {
        Fixture tbc = fixture(
                "700001",
                KICKOFF_SAT,
                false,
                "emirates stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);
        Fixture tvPicked = fixture(
                "700001",
                KICKOFF_SUN,
                true,
                "wembley stadium|london|england",
                FixtureStatusState.PRE,
                "STATUS_SCHEDULED",
                null,
                null,
                null);

        List<DetectedChange> changes = FixtureDiffer.diff(tbc, tvPicked);
        assertThat(changes)
                .containsExactly(
                        new DetectedChange(
                                FixtureChangeType.KICKOFF_MOVED, KICKOFF_SAT.toString(), KICKOFF_SUN.toString()),
                        new DetectedChange(FixtureChangeType.TIME_CONFIRMED, "false", "true"),
                        new DetectedChange(
                                FixtureChangeType.VENUE_CHANGED,
                                "emirates stadium|london|england",
                                "wembley stadium|london|england"));
    }

    private static Fixture fixture(
            String espnId,
            Instant kickoffAt,
            boolean timeValid,
            String venueKey,
            FixtureStatusState statusState,
            String statusName,
            String statusDetail,
            Integer homeScore,
            Integer awayScore) {
        return new Fixture(
                espnId,
                "eng.1",
                "359",
                "363",
                venueKey,
                kickoffAt,
                timeValid,
                false,
                statusState,
                statusName,
                statusDetail,
                homeScore,
                awayScore,
                "https://www.espn.com/soccer/match/_/gameId/" + espnId,
                Instant.parse("2026-03-01T12:00:00Z"),
                Instant.parse("2026-03-01T12:00:00Z"));
    }
}
