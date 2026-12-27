package com.footyplanner.catalog.application;

import com.footyplanner.catalog.application.ScoreboardSyncBatch.FixtureInput;
import com.footyplanner.catalog.application.ScoreboardSyncBatch.TeamInput;
import com.footyplanner.catalog.application.ScoreboardSyncBatch.VenueInput;
import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import com.footyplanner.catalog.domain.Fixture;
import com.footyplanner.catalog.domain.FixtureChangeRepository;
import com.footyplanner.catalog.domain.FixtureDiffer;
import com.footyplanner.catalog.domain.FixtureDiffer.DetectedChange;
import com.footyplanner.catalog.domain.FixtureRepository;
import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.TeamRepository;
import com.footyplanner.catalog.domain.UnknownCompetitionException;
import com.footyplanner.catalog.domain.Venue;
import com.footyplanner.catalog.domain.VenueKey;
import com.footyplanner.catalog.domain.VenueRepository;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the transactional batch upsert and fixture-diffing pipeline inside {@code catalog}.
 */
@Service
public class CatalogIngestionService {

    private final CompetitionRepository competitionRepository;
    private final TeamRepository teamRepository;
    private final VenueRepository venueRepository;
    private final FixtureRepository fixtureRepository;
    private final FixtureChangeRepository fixtureChangeRepository;

    public CatalogIngestionService(
            CompetitionRepository competitionRepository,
            TeamRepository teamRepository,
            VenueRepository venueRepository,
            FixtureRepository fixtureRepository,
            FixtureChangeRepository fixtureChangeRepository) {
        this.competitionRepository = competitionRepository;
        this.teamRepository = teamRepository;
        this.venueRepository = venueRepository;
        this.fixtureRepository = fixtureRepository;
        this.fixtureChangeRepository = fixtureChangeRepository;
    }

    @Transactional
    public ScoreboardSyncSummary syncScoreboard(ScoreboardSyncBatch batch) {
        Objects.requireNonNull(batch, "batch must not be null");

        String competitionSlug = batch.competitionSlug();
        competitionRepository
                .findBySlug(competitionSlug)
                .orElseThrow(() -> new UnknownCompetitionException(competitionSlug));

        if (batch.competitionCrestUrl() != null && !batch.competitionCrestUrl().isBlank()) {
            competitionRepository.updateEspnLogoUrl(competitionSlug, batch.competitionCrestUrl());
        }

        // Deduplicate parent rows within this batch before upserting so FK parents exist
        // before fixtures are written and repeat teams/venues are only upserted once.
        Map<String, TeamInput> uniqueTeams = new LinkedHashMap<>();
        Map<String, VenueInput> uniqueVenues = new LinkedHashMap<>();
        for (FixtureInput fixture : batch.fixtures()) {
            uniqueTeams.put(fixture.homeTeam().espnId(), fixture.homeTeam());
            uniqueTeams.put(fixture.awayTeam().espnId(), fixture.awayTeam());
            if (fixture.venue() != null) {
                VenueInput venue = fixture.venue();
                String venueKey = VenueKey.from(venue.name(), venue.city(), venue.country());
                uniqueVenues.put(venueKey, venue);
            }
        }

        Instant now = Instant.now();

        for (TeamInput team : uniqueTeams.values()) {
            teamRepository.upsert(new Team(
                    team.espnId(),
                    team.name(),
                    team.shortName(),
                    team.abbreviation(),
                    team.espnLogoUrl(),
                    null,
                    0,
                    now));
        }

        for (Map.Entry<String, VenueInput> entry : uniqueVenues.entrySet()) {
            VenueInput venue = entry.getValue();
            venueRepository.upsert(new Venue(
                    entry.getKey(), venue.name(), venue.city(), venue.country(), null, null, null, null, 0, null, now));
        }

        int changesDetected = 0;
        for (FixtureInput input : batch.fixtures()) {
            String venueKey = input.venue() == null
                    ? null
                    : VenueKey.from(
                            input.venue().name(),
                            input.venue().city(),
                            input.venue().country());

            Fixture incoming = new Fixture(
                    input.espnId(),
                    competitionSlug,
                    input.homeTeam().espnId(),
                    input.awayTeam().espnId(),
                    venueKey,
                    input.kickoffAt(),
                    input.timeValid(),
                    input.neutralSite(),
                    input.statusState(),
                    input.statusName(),
                    input.statusDetail(),
                    input.homeScore(),
                    input.awayScore(),
                    input.espnUrl(),
                    now,
                    now);

            Fixture existing = fixtureRepository.findByEspnId(incoming.espnId()).orElse(null);
            List<DetectedChange> changes = FixtureDiffer.diff(existing, incoming);

            fixtureRepository.upsert(incoming);

            for (DetectedChange change : changes) {
                fixtureChangeRepository.append(
                        incoming.espnId(), change.type().dbValue(), change.oldValue(), change.newValue());
            }
            changesDetected += changes.size();
        }

        return new ScoreboardSyncSummary(batch.fixtures().size(), changesDetected);
    }

    @Transactional(readOnly = true)
    public List<String> findActiveCompetitionSlugs() {
        return competitionRepository.findAllActive().stream()
                .map(Competition::slug)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<String> findLiveCompetitionSlugs(Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        return fixtureRepository.findLiveCompetitionSlugs(asOf);
    }
}
