package com.footyplanner.ingest.infrastructure;

import com.footyplanner.catalog.api.CatalogIngestionApi;
import com.footyplanner.catalog.api.SyncScoreboardCommand;
import com.footyplanner.catalog.api.SyncScoreboardCommand.FixtureDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.StatusStateDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.TeamDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.VenueDto;
import com.footyplanner.catalog.api.SyncScoreboardResult;
import com.footyplanner.ingest.domain.CatalogSyncResult;
import com.footyplanner.ingest.domain.FetchedScoreboard;
import com.footyplanner.ingest.domain.ScoreboardCatalogPort;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Outbound adapter bridging {@code ingest.domain.ScoreboardCatalogPort} to
 * {@code catalog.api.CatalogIngestionApi} within the modular monolith.
 */
@Component
class ScoreboardCatalogAdapter implements ScoreboardCatalogPort {

    private final CatalogIngestionApi catalogIngestionApi;

    ScoreboardCatalogAdapter(CatalogIngestionApi catalogIngestionApi) {
        this.catalogIngestionApi = catalogIngestionApi;
    }

    @Override
    public CatalogSyncResult syncScoreboard(FetchedScoreboard scoreboard) {
        Objects.requireNonNull(scoreboard, "scoreboard must not be null");
        SyncScoreboardCommand command = toCommand(scoreboard);
        SyncScoreboardResult result = catalogIngestionApi.syncScoreboard(command);
        return new CatalogSyncResult(result.fixturesUpserted(), result.changesDetected());
    }

    @Override
    public List<String> findActiveCompetitionSlugs() {
        return catalogIngestionApi.findActiveCompetitionSlugs();
    }

    @Override
    public List<String> findLiveCompetitionSlugs(Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        return catalogIngestionApi.findLiveCompetitionSlugs(asOf);
    }

    private static SyncScoreboardCommand toCommand(FetchedScoreboard scoreboard) {
        List<FixtureDto> fixtures = scoreboard.fixtures().stream()
                .map(ScoreboardCatalogAdapter::toFixtureDto)
                .toList();
        return new SyncScoreboardCommand(scoreboard.competitionSlug(), scoreboard.competitionCrestUrl(), fixtures);
    }

    private static FixtureDto toFixtureDto(FetchedScoreboard.Fixture fixture) {
        return new FixtureDto(
                fixture.espnId(),
                fixture.kickoffAt(),
                fixture.timeValid(),
                fixture.neutralSite(),
                toStatusStateDto(fixture.statusState()),
                fixture.statusName(),
                fixture.statusDetail(),
                toTeamDto(fixture.homeTeam()),
                toTeamDto(fixture.awayTeam()),
                fixture.homeScore(),
                fixture.awayScore(),
                fixture.venue() == null ? null : toVenueDto(fixture.venue()),
                fixture.espnUrl());
    }

    private static TeamDto toTeamDto(FetchedScoreboard.Team team) {
        return new TeamDto(team.espnId(), team.name(), team.shortName(), team.abbreviation(), team.espnLogoUrl());
    }

    private static VenueDto toVenueDto(FetchedScoreboard.Venue venue) {
        return new VenueDto(venue.name(), venue.city(), venue.country());
    }

    private static StatusStateDto toStatusStateDto(FetchedScoreboard.Status status) {
        return switch (status) {
            case PRE -> StatusStateDto.PRE;
            case IN -> StatusStateDto.IN;
            case POST -> StatusStateDto.POST;
        };
    }
}
