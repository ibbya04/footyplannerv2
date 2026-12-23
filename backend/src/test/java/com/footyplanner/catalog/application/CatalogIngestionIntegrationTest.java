package com.footyplanner.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.footyplanner.PostgresTestcontainersConfig;
import com.footyplanner.catalog.api.CatalogIngestionApi;
import com.footyplanner.catalog.api.SyncScoreboardCommand;
import com.footyplanner.catalog.api.SyncScoreboardCommand.FixtureDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.StatusStateDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.TeamDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.VenueDto;
import com.footyplanner.catalog.api.SyncScoreboardResult;
import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import com.footyplanner.catalog.domain.Fixture;
import com.footyplanner.catalog.domain.FixtureChange;
import com.footyplanner.catalog.domain.FixtureChangeRepository;
import com.footyplanner.catalog.domain.FixtureChangeType;
import com.footyplanner.catalog.domain.FixtureRepository;
import com.footyplanner.catalog.domain.FixtureStatusState;
import com.footyplanner.catalog.domain.TeamRepository;
import com.footyplanner.catalog.domain.UnknownCompetitionException;
import com.footyplanner.catalog.domain.VenueKey;
import com.footyplanner.catalog.domain.VenueRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@Tag("integration")
@Import(PostgresTestcontainersConfig.class)
@SpringBootTest
class CatalogIngestionIntegrationTest {

    private static final String COMPETITION_SLUG = "eng.1";
    private static final String CREST_URL = "https://a.espncdn.com/i/leaguelogos/soccer/500/23.png";

    private static final TeamDto ARSENAL =
            new TeamDto("359", "Arsenal", "Arsenal", "ARS", "https://example.test/ars.png");
    private static final TeamDto CHELSEA =
            new TeamDto("363", "Chelsea", "Chelsea", "CHE", "https://example.test/che.png");
    private static final TeamDto LIVERPOOL =
            new TeamDto("364", "Liverpool", "Liverpool", "LIV", "https://example.test/liv.png");

    private static final VenueDto EMIRATES = new VenueDto("Emirates Stadium", "London", "England");
    private static final String EMIRATES_KEY = VenueKey.from("Emirates Stadium", "London", "England");

    private static final Instant KICKOFF_1 = Instant.parse("2026-03-01T15:00:00Z");
    private static final Instant KICKOFF_2 = Instant.parse("2026-03-04T20:00:00Z");

    @Autowired
    private CatalogIngestionApi catalogIngestionApi;

    @Autowired
    private CompetitionRepository competitionRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private VenueRepository venueRepository;

    @MockitoSpyBean
    private FixtureRepository fixtureRepository;

    @Autowired
    private FixtureChangeRepository fixtureChangeRepository;

    @Autowired
    private JdbcClient jdbcClient;

    @BeforeEach
    void cleanDatabase() {
        reset(fixtureRepository);
        jdbcClient
                .sql("TRUNCATE catalog.fixture_changes, catalog.fixtures, catalog.venues, catalog.teams")
                .update();
        jdbcClient
                .sql("UPDATE catalog.competitions SET espn_logo_url = NULL WHERE slug = :slug")
                .param("slug", COMPETITION_SLUG)
                .update();
    }

    @Test
    void initialBatchInsertsDeduplicatedParentsBeforeFixturesDerivesVenueKeyAndUpdatesCompetitionCrest() {
        SyncScoreboardResult result = catalogIngestionApi.syncScoreboard(samplePremierLeagueCommand());

        assertThat(result).isEqualTo(new SyncScoreboardResult(2, 0));

        // 3 unique teams (Arsenal appears in both fixtures and is deduplicated)
        assertThat(countRows("catalog.teams")).isEqualTo(3);
        assertThat(teamRepository.findByEspnId("359")).isPresent();
        assertThat(teamRepository.findByEspnId("363")).isPresent();
        assertThat(teamRepository.findByEspnId("364")).isPresent();

        // 1 venue (second fixture has null venue) with derived VenueKey
        assertThat(countRows("catalog.venues")).isEqualTo(1);
        assertThat(venueRepository.findByVenueKey(EMIRATES_KEY)).isPresent();

        // 2 fixtures referencing the inserted teams and derived venue key
        assertThat(countRows("catalog.fixtures")).isEqualTo(2);
        Fixture first = fixtureRepository.findByEspnId("fx-1001").orElseThrow();
        assertThat(first.competitionSlug()).isEqualTo(COMPETITION_SLUG);
        assertThat(first.homeTeamId()).isEqualTo("359");
        assertThat(first.awayTeamId()).isEqualTo("363");
        assertThat(first.venueKey()).isEqualTo(EMIRATES_KEY);

        Fixture second = fixtureRepository.findByEspnId("fx-1002").orElseThrow();
        assertThat(second.venueKey()).isNull();

        // Competition crest URL updated on the seeded competition row
        Competition competition =
                competitionRepository.findBySlug(COMPETITION_SLUG).orElseThrow();
        assertThat(competition.espnLogoUrl()).isEqualTo(CREST_URL);

        // No changes logged on initial insert
        assertThat(countRows("catalog.fixture_changes")).isZero();
    }

    @Test
    void reSyncingIdenticalScoreboardIsIdempotentWithZeroChanges() {
        SyncScoreboardCommand command = samplePremierLeagueCommand();
        catalogIngestionApi.syncScoreboard(command);

        SyncScoreboardResult secondResult = catalogIngestionApi.syncScoreboard(command);

        assertThat(secondResult).isEqualTo(new SyncScoreboardResult(2, 0));
        assertThat(countRows("catalog.teams")).isEqualTo(3);
        assertThat(countRows("catalog.venues")).isEqualTo(1);
        assertThat(countRows("catalog.fixtures")).isEqualTo(2);
        assertThat(countRows("catalog.fixture_changes")).isZero();
    }

    @Test
    void reSyncingWithTrackedAndUntrackedChangesRecordsOnlyTrackedFixtureChanges() {
        catalogIngestionApi.syncScoreboard(samplePremierLeagueCommand());

        // Fixture 1: tracked changes (kickoff moved + postponed) -> 2 fixture_changes rows
        Instant movedKickoff = Instant.parse("2026-03-02T19:45:00Z");
        FixtureDto postponedFixture = new FixtureDto(
                "fx-1001",
                movedKickoff,
                true,
                false,
                StatusStateDto.POST,
                "STATUS_POSTPONED",
                "Postponed",
                ARSENAL,
                CHELSEA,
                null,
                null,
                EMIRATES,
                "https://example.test/fx-1001");

        // Fixture 2: routine live update (PRE -> IN + score 1-0) -> 0 fixture_changes rows
        FixtureDto liveFixture = new FixtureDto(
                "fx-1002",
                KICKOFF_2,
                true,
                false,
                StatusStateDto.IN,
                "STATUS_FIRST_HALF",
                "32'",
                LIVERPOOL,
                ARSENAL,
                1,
                0,
                null,
                "https://example.test/fx-1002");

        SyncScoreboardResult result = catalogIngestionApi.syncScoreboard(
                new SyncScoreboardCommand(COMPETITION_SLUG, CREST_URL, List.of(postponedFixture, liveFixture)));

        assertThat(result).isEqualTo(new SyncScoreboardResult(2, 2));

        List<FixtureChange> fx1Changes = fixtureChangeRepository.findByFixtureEspnId("fx-1001");
        assertThat(fx1Changes)
                .extracting(FixtureChange::changeType, FixtureChange::oldValue, FixtureChange::newValue)
                .containsExactlyInAnyOrder(
                        tuple(FixtureChangeType.KICKOFF_MOVED.dbValue(), KICKOFF_1.toString(), movedKickoff.toString()),
                        tuple(FixtureChangeType.STATUS_CHANGED.dbValue(), "STATUS_SCHEDULED", "STATUS_POSTPONED"));

        // Fixture 2 updated in catalog.fixtures, but zero fixture_changes logged
        Fixture updatedFx2 = fixtureRepository.findByEspnId("fx-1002").orElseThrow();
        assertThat(updatedFx2.statusState()).isEqualTo(FixtureStatusState.IN);
        assertThat(updatedFx2.homeScore()).isEqualTo(1);
        assertThat(updatedFx2.awayScore()).isEqualTo(0);
        assertThat(fixtureChangeRepository.findByFixtureEspnId("fx-1002")).isEmpty();
    }

    @Test
    void unknownCompetitionSlugThrowsAndWritesNothing() {
        SyncScoreboardCommand unknownCommand = new SyncScoreboardCommand(
                "does.not.exist", CREST_URL, samplePremierLeagueCommand().fixtures());

        assertThatThrownBy(() -> catalogIngestionApi.syncScoreboard(unknownCommand))
                .isInstanceOf(UnknownCompetitionException.class)
                .hasMessageContaining("does.not.exist");

        assertThat(countRows("catalog.teams")).isZero();
        assertThat(countRows("catalog.venues")).isZero();
        assertThat(countRows("catalog.fixtures")).isZero();
        assertThat(countRows("catalog.fixture_changes")).isZero();
    }

    @Test
    void failureMidBatchRollsBackEntireCatalogTransaction() {
        doThrow(new RuntimeException("Simulated mid-batch DB failure"))
                .when(fixtureRepository)
                .upsert(any(Fixture.class));

        assertThatThrownBy(() -> catalogIngestionApi.syncScoreboard(samplePremierLeagueCommand()))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Simulated mid-batch DB failure");

        // Teams, venues, fixtures, and competition crest update must all be rolled back
        assertThat(countRows("catalog.teams")).isZero();
        assertThat(countRows("catalog.venues")).isZero();
        assertThat(countRows("catalog.fixtures")).isZero();
        assertThat(countRows("catalog.fixture_changes")).isZero();
        Competition competition =
                competitionRepository.findBySlug(COMPETITION_SLUG).orElseThrow();
        assertThat(competition.espnLogoUrl()).isNull();
    }

    private static SyncScoreboardCommand samplePremierLeagueCommand() {
        FixtureDto fixture1 = new FixtureDto(
                "fx-1001",
                KICKOFF_1,
                true,
                false,
                StatusStateDto.PRE,
                "STATUS_SCHEDULED",
                "Sun, Mar 1 at 3:00 PM GMT",
                ARSENAL,
                CHELSEA,
                null,
                null,
                EMIRATES,
                "https://example.test/fx-1001");
        FixtureDto fixture2 = new FixtureDto(
                "fx-1002",
                KICKOFF_2,
                true,
                false,
                StatusStateDto.PRE,
                "STATUS_SCHEDULED",
                "Wed, Mar 4 at 8:00 PM GMT",
                LIVERPOOL,
                ARSENAL,
                null,
                null,
                null,
                "https://example.test/fx-1002");
        return new SyncScoreboardCommand(COMPETITION_SLUG, CREST_URL, List.of(fixture1, fixture2));
    }

    private long countRows(String table) {
        return jdbcClient.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
