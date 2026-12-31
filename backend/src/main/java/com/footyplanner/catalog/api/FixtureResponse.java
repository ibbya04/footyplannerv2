package com.footyplanner.catalog.api;

import com.footyplanner.catalog.domain.FixtureView;
import com.footyplanner.catalog.domain.FixtureView.TeamView;
import com.footyplanner.catalog.domain.FixtureView.VenueView;
import java.time.Instant;

public record FixtureResponse(
        String id,
        String comp,
        Instant kickoff,
        boolean timeConfirmed,
        FixtureStatusResponse status,
        TeamResponse home,
        TeamResponse away,
        ScoreResponse score,
        VenueResponse venue,
        boolean neutral,
        String url,
        Double distanceKm) {

    public record FixtureStatusResponse(String state, String name, String detail) {}

    public record TeamResponse(String id, String name, String shortName, String abbreviation, String crest) {}

    public record ScoreResponse(Integer home, Integer away) {}

    public record VenueResponse(String name, String city, String country, Double lat, Double lng, String precision) {}

    public static FixtureResponse from(FixtureView view, CrestUrlResolver crestUrlResolver) {
        ScoreResponse score = (view.homeScore() == null && view.awayScore() == null)
                ? null
                : new ScoreResponse(view.homeScore(), view.awayScore());

        return new FixtureResponse(
                view.id(),
                view.competitionSlug(),
                view.kickoffAt(),
                view.timeConfirmed(),
                new FixtureStatusResponse(view.statusState().dbValue(), view.statusName(), view.statusDetail()),
                toTeamResponse(view.home(), crestUrlResolver),
                toTeamResponse(view.away(), crestUrlResolver),
                score,
                toVenueResponse(view.venue()),
                view.neutralSite(),
                view.espnUrl(),
                view.distanceKm());
    }

    private static TeamResponse toTeamResponse(TeamView team, CrestUrlResolver crestUrlResolver) {
        return new TeamResponse(
                team.id(),
                team.name(),
                team.shortName(),
                team.abbreviation(),
                crestUrlResolver.resolve(team.crestKey(), team.espnLogoUrl()));
    }

    private static VenueResponse toVenueResponse(VenueView venue) {
        if (venue == null) {
            return null;
        }
        return new VenueResponse(
                venue.name(),
                venue.city(),
                venue.country(),
                venue.lat(),
                venue.lng(),
                venue.precision() == null ? null : venue.precision().dbValue());
    }
}
