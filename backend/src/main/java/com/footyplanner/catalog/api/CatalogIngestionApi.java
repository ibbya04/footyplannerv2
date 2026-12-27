package com.footyplanner.catalog.api;

import com.footyplanner.catalog.api.SyncScoreboardCommand.FixtureDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.StatusStateDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.TeamDto;
import com.footyplanner.catalog.api.SyncScoreboardCommand.VenueDto;
import com.footyplanner.catalog.application.CatalogIngestionService;
import com.footyplanner.catalog.application.ScoreboardSyncBatch;
import com.footyplanner.catalog.application.ScoreboardSyncBatch.FixtureInput;
import com.footyplanner.catalog.application.ScoreboardSyncBatch.TeamInput;
import com.footyplanner.catalog.application.ScoreboardSyncBatch.VenueInput;
import com.footyplanner.catalog.application.ScoreboardSyncSummary;
import com.footyplanner.catalog.domain.FixtureStatusState;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Public in-process facade for other modules (such as {@code ingest}) to sync
 * scoreboard data into {@code catalog} without accessing {@code catalog} internals.
 */
@Component
public class CatalogIngestionApi {

    private final CatalogIngestionService catalogIngestionService;

    public CatalogIngestionApi(CatalogIngestionService catalogIngestionService) {
        this.catalogIngestionService = catalogIngestionService;
    }

    public SyncScoreboardResult syncScoreboard(SyncScoreboardCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        ScoreboardSyncBatch batch = toBatch(command);
        ScoreboardSyncSummary summary = catalogIngestionService.syncScoreboard(batch);
        return new SyncScoreboardResult(summary.fixturesUpserted(), summary.changesDetected());
    }

    public List<String> findActiveCompetitionSlugs() {
        return catalogIngestionService.findActiveCompetitionSlugs();
    }

    public List<String> findLiveCompetitionSlugs(Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        return catalogIngestionService.findLiveCompetitionSlugs(asOf);
    }

    private static ScoreboardSyncBatch toBatch(SyncScoreboardCommand command) {
        List<FixtureInput> fixtures = command.fixtures().stream()
                .map(CatalogIngestionApi::toFixtureInput)
                .toList();
        return new ScoreboardSyncBatch(command.competitionSlug(), command.competitionCrestUrl(), fixtures);
    }

    private static FixtureInput toFixtureInput(FixtureDto dto) {
        return new FixtureInput(
                dto.espnId(),
                dto.kickoffAt(),
                dto.timeValid(),
                dto.neutralSite(),
                toStatusState(dto.statusState()),
                dto.statusName(),
                dto.statusDetail(),
                toTeamInput(dto.homeTeam()),
                toTeamInput(dto.awayTeam()),
                dto.homeScore(),
                dto.awayScore(),
                dto.venue() == null ? null : toVenueInput(dto.venue()),
                dto.espnUrl());
    }

    private static TeamInput toTeamInput(TeamDto dto) {
        return new TeamInput(dto.espnId(), dto.name(), dto.shortName(), dto.abbreviation(), dto.espnLogoUrl());
    }

    private static VenueInput toVenueInput(VenueDto dto) {
        return new VenueInput(dto.name(), dto.city(), dto.country());
    }

    private static FixtureStatusState toStatusState(StatusStateDto statusState) {
        return switch (statusState) {
            case PRE -> FixtureStatusState.PRE;
            case IN -> FixtureStatusState.IN;
            case POST -> FixtureStatusState.POST;
        };
    }
}
