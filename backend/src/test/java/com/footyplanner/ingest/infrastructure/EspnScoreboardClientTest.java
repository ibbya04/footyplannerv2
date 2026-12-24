package com.footyplanner.ingest.infrastructure;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.ingest.domain.FetchedScoreboard;
import com.footyplanner.ingest.domain.UpstreamClientException;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

class EspnScoreboardClientTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private EspnScoreboardClient client;

    @BeforeEach
    void setUp() {
        IngestHttpProperties properties = new IngestHttpProperties(
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                Duration.ofSeconds(1),
                Duration.ofMillis(500),
                "FootyPlanner-Test/2.0");
        RestClient restClient = new IngestHttpConfig().espnRestClient(RestClient.builder(), properties);
        client = new EspnScoreboardClient(restClient, TestUpstreamResilience.singleAttempt());
    }

    @Test
    void fetchesAndMapsReferenceEspnScoreboardFixture() throws IOException {
        String body = Files.readString(Path.of("../reference-data/espn/eng.1-202611.json"));

        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .withQueryParam("dates", equalTo("20261101-20261130"))
                .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(body)));

        FetchedScoreboard board =
                client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));

        assertThat(board.competitionSlug()).isEqualTo("eng.1");
        assertThat(board.competitionCrestUrl()).isEqualTo("https://a.espncdn.com/i/leaguelogos/soccer/500/23.png");
        assertThat(board.fixtures()).hasSize(4);

        // Finished match (POST) — scores populated
        FetchedScoreboard.Fixture finished = board.fixtures().getFirst();
        assertThat(finished.espnId()).isEqualTo("401879246");
        assertThat(finished.kickoffAt()).isEqualTo(Instant.parse("2026-11-01T16:30:00Z"));
        assertThat(finished.timeValid()).isTrue();
        assertThat(finished.neutralSite()).isFalse();
        assertThat(finished.statusState()).isEqualTo(FetchedScoreboard.Status.POST);
        assertThat(finished.statusName()).isEqualTo("STATUS_FULL_TIME");
        assertThat(finished.statusDetail()).isEqualTo("FT");
        assertThat(finished.homeTeam().espnId()).isEqualTo("364");
        assertThat(finished.homeTeam().name()).isEqualTo("Liverpool");
        assertThat(finished.awayTeam().espnId()).isEqualTo("359");
        assertThat(finished.awayTeam().name()).isEqualTo("Arsenal");
        assertThat(finished.homeScore()).isEqualTo(0);
        assertThat(finished.awayScore()).isEqualTo(1);
        assertThat(finished.venue()).isNotNull();
        assertThat(finished.venue().name()).isEqualTo("Anfield");
        assertThat(finished.venue().city()).isEqualTo("Liverpool");
        assertThat(finished.venue().country()).isEqualTo("England");
        assertThat(finished.espnUrl())
                .isEqualTo("https://www.espn.com/soccer/match/_/gameId/401879246/arsenal-liverpool");

        // Scheduled match (PRE) — scores should be null even though ESPN sends "0"
        FetchedScoreboard.Fixture scheduled = board.fixtures().get(2);
        assertThat(scheduled.espnId()).isEqualTo("401879233");
        assertThat(scheduled.statusState()).isEqualTo(FetchedScoreboard.Status.PRE);
        assertThat(scheduled.homeTeam().shortName()).isEqualTo("Man City");
        assertThat(scheduled.homeScore()).isNull();
        assertThat(scheduled.awayScore()).isNull();
    }

    @Test
    void rejectsInvalidInputsWithoutCallingUpstream() {
        LocalDate nov1 = LocalDate.of(2026, 11, 1);
        LocalDate nov30 = LocalDate.of(2026, 11, 30);

        assertThatThrownBy(() -> client.fetchScoreboard(null, nov1, nov30))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchScoreboard("   ", nov1, nov30))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", null, nov30)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", nov1, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", nov30, nov1))
                .isInstanceOf(IllegalArgumentException.class);

        wireMock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void returnsEmptyFixturesWhenEventsIsNull() {
        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .withQueryParam("dates", equalTo("20261101-20261130"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"leagues\":[],\"events\":null}")));

        FetchedScoreboard board =
                client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));

        assertThat(board.fixtures()).isEmpty();
    }

    @Test
    void formatsSingleDayWithoutRangeHyphen() {
        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .withQueryParam("dates", equalTo("20261121"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"leagues\":[],\"events\":[]}")));

        FetchedScoreboard board =
                client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 21));

        assertThat(board.fixtures()).isEmpty();
    }

    @Test
    void throwsNonRetryableExceptionOn403() {
        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .willReturn(aResponse().withStatus(403).withBody("Forbidden")));

        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(UpstreamClientException.class)
                .hasMessageContaining("403")
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(false);
    }

    @Test
    void throwsRetryableExceptionOn429And503() {
        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(UpstreamClientException.class)
                .hasMessageContaining("503")
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(true);

        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .willReturn(aResponse().withStatus(429)));

        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(UpstreamClientException.class)
                .hasMessageContaining("429")
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(true);
    }

    @Test
    void throwsRetryableExceptionOnReadTimeout() {
        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withFixedDelay(1500)
                        .withBody("{\"leagues\":[],\"events\":[]}")));

        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(UpstreamClientException.class)
                .hasMessageContaining("timeout")
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(true);
    }

    @Test
    void throwsNonRetryableExceptionOnMalformedJson() {
        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("<html>not json</html>")));

        assertThatThrownBy(() -> client.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
                .isInstanceOf(UpstreamClientException.class)
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(false);
    }

    @Test
    void retriesTransient503AndSucceedsThroughResilienceLayer() {
        IngestHttpProperties properties = new IngestHttpProperties(
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                Duration.ofSeconds(1),
                Duration.ofMillis(500),
                "FootyPlanner-Test/2.0");
        RestClient restClient = new IngestHttpConfig().espnRestClient(RestClient.builder(), properties);
        EspnScoreboardClient retryingClient =
                new EspnScoreboardClient(restClient, TestUpstreamResilience.fastRetries(3));

        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .inScenario("espn-retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("recovered"));

        wireMock.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .inScenario("espn-retry")
                .whenScenarioStateIs("recovered")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"leagues\":[],\"events\":[]}")));

        FetchedScoreboard board =
                retryingClient.fetchScoreboard("eng.1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1));

        assertThat(board.fixtures()).isEmpty();
        wireMock.verify(2, getRequestedFor(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard")));
    }
}
