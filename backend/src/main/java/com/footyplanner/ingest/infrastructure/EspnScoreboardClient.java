package com.footyplanner.ingest.infrastructure;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.footyplanner.ingest.domain.FetchedScoreboard;
import com.footyplanner.ingest.domain.ScoreboardClient;
import com.footyplanner.ingest.domain.UpstreamClientException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class EspnScoreboardClient implements ScoreboardClient {

    private static final DateTimeFormatter ESPN_DATE_FORMAT = DateTimeFormatter.BASIC_ISO_DATE;

    private final RestClient restClient;
    private final UpstreamResilience resilience;

    EspnScoreboardClient(@Qualifier("espnRestClient") RestClient restClient, UpstreamResilience resilience) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
        this.resilience = Objects.requireNonNull(resilience, "resilience must not be null");
    }

    @Override
    public FetchedScoreboard fetchScoreboard(String competitionSlug, LocalDate from, LocalDate to) {
        if (competitionSlug == null || competitionSlug.isBlank()) {
            throw new IllegalArgumentException("competitionSlug must not be blank");
        }
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("to must not be before from");
        }

        String dates = formatDateRange(from, to);
        EspnResponse response = resilience.execute(Upstream.ESPN, () -> query(competitionSlug, dates));
        return mapResponse(competitionSlug, response);
    }

    private EspnResponse query(String competitionSlug, String dates) {
        EspnResponse response;
        try {
            response = restClient
                    .get()
                    .uri("/apis/site/v2/sports/soccer/{slug}/scoreboard?dates={dates}", competitionSlug, dates)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        int status = res.getStatusCode().value();
                        boolean retryable = status == 429 || status >= 500;
                        throw new UpstreamClientException(
                                "ESPN scoreboard request for "
                                        + competitionSlug
                                        + " ("
                                        + dates
                                        + ") failed with HTTP "
                                        + status,
                                retryable);
                    })
                    .body(EspnResponse.class);
        } catch (UpstreamClientException e) {
            throw e;
        } catch (ResourceAccessException | CancellationException e) {
            throw new UpstreamClientException(
                    "ESPN scoreboard request for " + competitionSlug + " failed due to network/timeout error", true, e);
        } catch (RestClientException e) {
            throw new UpstreamClientException(
                    "ESPN scoreboard response for " + competitionSlug + " could not be parsed", false, e);
        }

        if (response == null) {
            throw new UpstreamClientException("ESPN scoreboard response for " + competitionSlug + " was empty", false);
        }
        return response;
    }

    private static String formatDateRange(LocalDate from, LocalDate to) {
        String start = from.format(ESPN_DATE_FORMAT);
        if (from.equals(to)) {
            return start;
        }
        return start + "-" + to.format(ESPN_DATE_FORMAT);
    }

    private static FetchedScoreboard mapResponse(String competitionSlug, EspnResponse response) {
        String competitionCrestUrl = extractCompetitionCrestUrl(response.leagues());
        List<FetchedScoreboard.Fixture> fixtures = new ArrayList<>();

        if (response.events() != null) {
            for (EspnEvent event : response.events()) {
                FetchedScoreboard.Fixture mapped = mapEvent(competitionSlug, event);
                if (mapped != null) {
                    fixtures.add(mapped);
                }
            }
        }

        return new FetchedScoreboard(competitionSlug, competitionCrestUrl, fixtures);
    }

    private static String extractCompetitionCrestUrl(List<EspnLeague> leagues) {
        if (leagues == null || leagues.isEmpty() || leagues.getFirst().logos() == null) {
            return null;
        }
        List<EspnLogo> logos = leagues.getFirst().logos();
        for (EspnLogo logo : logos) {
            if (logo.rel() != null && logo.rel().contains("default") && isNonBlank(logo.href())) {
                return logo.href();
            }
        }
        for (EspnLogo logo : logos) {
            if (isNonBlank(logo.href())) {
                return logo.href();
            }
        }
        return null;
    }

    private static FetchedScoreboard.Fixture mapEvent(String competitionSlug, EspnEvent event) {
        if (event == null
                || !isNonBlank(event.id())
                || event.competitions() == null
                || event.competitions().isEmpty()) {
            return null;
        }

        EspnCompetition comp = event.competitions().getFirst();
        if (comp == null || comp.competitors() == null) {
            return null;
        }

        EspnCompetitor home = findCompetitor(comp.competitors(), "home");
        EspnCompetitor away = findCompetitor(comp.competitors(), "away");
        if (home == null || away == null || home.team() == null || away.team() == null) {
            return null;
        }

        String dateStr = isNonBlank(comp.date()) ? comp.date() : event.date();
        if (!isNonBlank(dateStr)) {
            return null;
        }
        Instant kickoffAt = OffsetDateTime.parse(dateStr).toInstant();

        EspnStatus status = comp.status() != null ? comp.status() : event.status();
        EspnStatusType statusType = status != null ? status.type() : null;
        FetchedScoreboard.Status statusState = mapStatusState(statusType != null ? statusType.state() : null);
        String statusName = statusType != null && isNonBlank(statusType.name()) ? statusType.name() : "STATUS_UNKNOWN";
        String statusDetail = extractStatusDetail(statusType);

        boolean timeValid = comp.timeValid() == null || comp.timeValid();
        boolean neutralSite = Boolean.TRUE.equals(comp.neutralSite());

        Integer homeScore = statusState == FetchedScoreboard.Status.PRE ? null : parseScore(home.score());
        Integer awayScore = statusState == FetchedScoreboard.Status.PRE ? null : parseScore(away.score());

        return new FetchedScoreboard.Fixture(
                event.id(),
                competitionSlug,
                kickoffAt,
                timeValid,
                neutralSite,
                statusState,
                statusName,
                statusDetail,
                mapTeam(home.team()),
                mapTeam(away.team()),
                homeScore,
                awayScore,
                mapVenue(comp.venue()),
                extractSummaryUrl(event.links()));
    }

    private static EspnCompetitor findCompetitor(List<EspnCompetitor> competitors, String side) {
        for (EspnCompetitor competitor : competitors) {
            if (competitor != null && side.equalsIgnoreCase(competitor.homeAway())) {
                return competitor;
            }
        }
        return null;
    }

    private static FetchedScoreboard.Status mapStatusState(String state) {
        if (state == null) {
            return FetchedScoreboard.Status.PRE;
        }
        return switch (state.toLowerCase(Locale.ROOT)) {
            case "in" -> FetchedScoreboard.Status.IN;
            case "post" -> FetchedScoreboard.Status.POST;
            default -> FetchedScoreboard.Status.PRE;
        };
    }

    private static String extractStatusDetail(EspnStatusType statusType) {
        if (statusType == null) {
            return null;
        }
        if (isNonBlank(statusType.shortDetail())) {
            return statusType.shortDetail();
        }
        return isNonBlank(statusType.detail()) ? statusType.detail() : null;
    }

    private static Integer parseScore(String rawScore) {
        if (!isNonBlank(rawScore)) {
            return null;
        }
        try {
            return Integer.valueOf(rawScore.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static FetchedScoreboard.Team mapTeam(EspnTeam team) {
        String name = isNonBlank(team.displayName()) ? team.displayName() : team.name();
        return new FetchedScoreboard.Team(team.id(), name, team.shortDisplayName(), team.abbreviation(), team.logo());
    }

    private static FetchedScoreboard.Venue mapVenue(EspnVenue venue) {
        if (venue == null || !isNonBlank(venue.fullName())) {
            return null;
        }
        String city = venue.address() != null ? venue.address().city() : null;
        String country = venue.address() != null ? venue.address().country() : null;
        return new FetchedScoreboard.Venue(venue.id(), venue.fullName(), city, country);
    }

    private static String extractSummaryUrl(List<EspnLink> links) {
        if (links == null) {
            return null;
        }
        for (EspnLink link : links) {
            if (link != null && link.rel() != null && link.rel().contains("summary") && isNonBlank(link.href())) {
                return link.href();
            }
        }
        return null;
    }

    private static boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnResponse(List<EspnLeague> leagues, List<EspnEvent> events) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnLeague(String id, String slug, List<EspnLogo> logos) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnLogo(String href, List<String> rel) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnEvent(
            String id, String date, EspnStatus status, List<EspnLink> links, List<EspnCompetition> competitions) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnLink(List<String> rel, String href) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnCompetition(
            String id,
            String date,
            Boolean timeValid,
            Boolean neutralSite,
            EspnVenue venue,
            EspnStatus status,
            List<EspnCompetitor> competitors) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnStatus(EspnStatusType type) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnStatusType(String name, String state, String detail, String shortDetail) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnVenue(String id, String fullName, EspnAddress address) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnAddress(String city, String country) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnCompetitor(String id, String homeAway, String score, EspnTeam team) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EspnTeam(
            String id, String abbreviation, String displayName, String shortDisplayName, String name, String logo) {}
}
