package com.footyplanner;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.footyplanner.catalog.domain.Fixture;
import com.footyplanner.catalog.domain.FixtureRepository;
import com.footyplanner.catalog.domain.FixtureStatusState;
import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.TeamRepository;
import com.footyplanner.catalog.domain.Venue;
import com.footyplanner.catalog.domain.VenueKey;
import com.footyplanner.catalog.domain.VenuePrecision;
import com.footyplanner.catalog.domain.VenueRepository;
import com.footyplanner.ingest.application.LiveRefreshOrchestrator;
import com.footyplanner.ingest.application.LiveRefreshTickSummary;
import com.footyplanner.ingest.application.SweepOrchestrator;
import com.footyplanner.ingest.application.SweepPolicy;
import com.footyplanner.ingest.application.SweepTickSummary;
import com.footyplanner.ingest.application.VenueGeocodingService;
import com.footyplanner.ingest.domain.IngestQueueItem;
import com.footyplanner.ingest.domain.IngestQueueRepository;
import com.footyplanner.ingest.domain.IngestQueueStatus;
import com.footyplanner.ingest.domain.VenueGeocodingSummary;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@Tag("integration")
@Import(PostgresTestcontainersConfig.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IngestionResilienceIntegrationTest {

    @RegisterExtension
    static final WireMockExtension WIREMOCK = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void overrideResilienceAndEndpointProperties(DynamicPropertyRegistry registry) {
        registry.add("ingest.espn.base-url", WIREMOCK::baseUrl);
        registry.add("ingest.photon.base-url", WIREMOCK::baseUrl);
        registry.add("ingest.connect-timeout", () -> "300ms");
        registry.add("ingest.read-timeout", () -> "300ms");

        registry.add("resilience4j.retry.instances.espn.wait-duration", () -> "20ms");
        registry.add("resilience4j.retry.instances.photon.wait-duration", () -> "20ms");

        registry.add("resilience4j.circuitbreaker.instances.espn.wait-duration-in-open-state", () -> "500ms");
        registry.add("resilience4j.circuitbreaker.instances.photon.wait-duration-in-open-state", () -> "500ms");

        registry.add("resilience4j.ratelimiter.instances.espn.limit-for-period", () -> "100");
        registry.add("resilience4j.ratelimiter.instances.photon.limit-for-period", () -> "100");
    }

    @Autowired
    private SweepOrchestrator sweepOrchestrator;

    @Autowired
    private LiveRefreshOrchestrator liveRefreshOrchestrator;

    @Autowired
    private VenueGeocodingService venueGeocodingService;

    @Autowired
    private IngestQueueRepository ingestQueueRepository;

    @Autowired
    private FixtureRepository fixtureRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private Clock clock;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void resetState() {
        WIREMOCK.resetAll();
        circuitBreakerRegistry.getAllCircuitBreakers().forEach(CircuitBreaker::reset);

        jdbcClient
                .sql("TRUNCATE catalog.fixture_changes, catalog.fixtures, catalog.venues, catalog.teams, "
                        + "ingest.ingest_runs, ingest.ingest_queue")
                .update();
        jdbcClient.sql("UPDATE catalog.competitions SET active = TRUE").update();
    }

    @Test
    void slowHttpTimeoutsRetryTripCircuitBreakerAndPreserveRemainingQueueItems() {
        setActiveCompetitions("eng.1", "esp.1", "fra.1", "ger.1");
        String currentMonth =
                YearMonth.from(clock.instant().atZone(ZoneOffset.UTC)).toString();

        // Exceeds the 300ms RestClient read-timeout to trigger real socket timeouts
        WIREMOCK.stubFor(get(urlPathMatching("/apis/site/v2/sports/soccer/.*/scoreboard"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(600).withBody("{}")));

        SweepTickSummary sweepSummary = sweepOrchestrator.runSweepTick(sweepPolicy(4));

        // 2 items * 3 retry attempts = 6 timeout failures -> trips espn breaker (minimum-number-of-calls = 6).
        // 3rd item immediately sees OPEN breaker -> UpstreamUnavailableException -> aborts tick.
        assertThat(sweepSummary.seeded()).isEqualTo(4);
        assertThat(sweepSummary.processed()).isEqualTo(2);
        assertThat(sweepSummary.succeeded()).isZero();
        assertThat(sweepSummary.failed()).isEqualTo(2);
        assertThat(sweepSummary.abortedByUpstream()).isTrue();

        CircuitBreaker espnBreaker = circuitBreakerRegistry.circuitBreaker("espn");
        assertThat(espnBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        WIREMOCK.verify(3, getRequestedFor(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard")));
        WIREMOCK.verify(3, getRequestedFor(urlPathEqualTo("/apis/site/v2/sports/soccer/esp.1/scoreboard")));
        WIREMOCK.verify(0, getRequestedFor(urlPathEqualTo("/apis/site/v2/sports/soccer/fra.1/scoreboard")));
        WIREMOCK.verify(0, getRequestedFor(urlPathEqualTo("/apis/site/v2/sports/soccer/ger.1/scoreboard")));

        IngestQueueItem eng1 =
                ingestQueueRepository.findByKey("eng.1", currentMonth).orElseThrow();
        IngestQueueItem esp1 =
                ingestQueueRepository.findByKey("esp.1", currentMonth).orElseThrow();
        IngestQueueItem fra1 =
                ingestQueueRepository.findByKey("fra.1", currentMonth).orElseThrow();
        IngestQueueItem ger1 =
                ingestQueueRepository.findByKey("ger.1", currentMonth).orElseThrow();

        assertThat(eng1.lastStatus()).isEqualTo(IngestQueueStatus.ERROR);
        assertThat(eng1.consecutiveErrors()).isEqualTo(1);
        assertThat(esp1.lastStatus()).isEqualTo(IngestQueueStatus.ERROR);
        assertThat(esp1.consecutiveErrors()).isEqualTo(1);

        // Untouched queue items must not have consecutive_errors poisoned by the open circuit
        assertThat(fra1.lastStatus()).isNull();
        assertThat(fra1.lastFetchedAt()).isNull();
        assertThat(fra1.consecutiveErrors()).isZero();
        assertThat(fra1.lastError()).isNull();
        assertThat(ger1.lastStatus()).isNull();
        assertThat(ger1.consecutiveErrors()).isZero();

        // Live refresh shares the espn breaker and must also short-circuit without calling WireMock
        seedLiveFixture("eng.1", "900101");
        LiveRefreshTickSummary liveSummary = liveRefreshOrchestrator.runLiveRefreshTick();

        assertThat(liveSummary.targeted()).isEqualTo(1);
        assertThat(liveSummary.succeeded()).isZero();
        assertThat(liveSummary.failed()).isZero();
        assertThat(liveSummary.abortedByUpstream()).isTrue();
        WIREMOCK.verify(3, getRequestedFor(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard")));
    }

    @Test
    void espnRecoversThroughTransientBlipAndOpenToHalfOpenToClosedLifecycle() throws InterruptedException {
        // Part A: transient 503s recover via Retry on attempt 3
        setActiveCompetitions("eng.1");
        String currentMonth =
                YearMonth.from(clock.instant().atZone(ZoneOffset.UTC)).toString();

        WIREMOCK.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .inScenario("transient-503")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("attempt-2"));
        WIREMOCK.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .inScenario("transient-503")
                .whenScenarioStateIs("attempt-2")
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("attempt-3"));
        WIREMOCK.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .inScenario("transient-503")
                .whenScenarioStateIs("attempt-3")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(singleFixtureScoreboardJson("eng.1", "800101"))));

        SweepTickSummary transientSummary = sweepOrchestrator.runSweepTick(sweepPolicy(5));

        assertThat(transientSummary.succeeded()).isEqualTo(1);
        assertThat(transientSummary.failed()).isZero();
        assertThat(transientSummary.abortedByUpstream()).isFalse();
        WIREMOCK.verify(3, getRequestedFor(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard")));
        assertThat(circuitBreakerRegistry.circuitBreaker("espn").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(fixtureRepository.findByEspnId("800101")).isPresent();
        assertThat(ingestQueueRepository
                        .findByKey("eng.1", currentMonth)
                        .orElseThrow()
                        .lastStatus())
                .isEqualTo(IngestQueueStatus.OK);

        // Part B: sustained outage trips OPEN -> cooldown to HALF_OPEN -> probes succeed -> CLOSED
        resetState();
        setActiveCompetitions("eng.1", "esp.1", "fra.1");
        WIREMOCK.stubFor(get(urlPathMatching("/apis/site/v2/sports/soccer/.*/scoreboard"))
                .willReturn(aResponse().withStatus(503)));

        SweepTickSummary outageSummary = sweepOrchestrator.runSweepTick(sweepPolicy(5));
        CircuitBreaker espnBreaker = circuitBreakerRegistry.circuitBreaker("espn");

        assertThat(outageSummary.abortedByUpstream()).isTrue();
        assertThat(espnBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        awaitBreakerState(espnBreaker, CircuitBreaker.State.HALF_OPEN, Duration.ofSeconds(3));

        // Upstream recovers; make all 3 items due so all 3 HALF_OPEN probes run and close the breaker
        WIREMOCK.resetAll();
        stubScoreboardOk("eng.1", "800201");
        stubScoreboardOk("esp.1", "800202");
        stubScoreboardOk("fra.1", "800203");
        makeAllQueueItemsDueNow();

        SweepTickSummary recoverySummary = sweepOrchestrator.runSweepTick(sweepPolicy(5));

        assertThat(recoverySummary.succeeded()).isEqualTo(3);
        assertThat(recoverySummary.failed()).isZero();
        assertThat(recoverySummary.abortedByUpstream()).isFalse();
        assertThat(espnBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(fixtureRepository.findByEspnId("800201")).isPresent();
        assertThat(fixtureRepository.findByEspnId("800202")).isPresent();
        assertThat(fixtureRepository.findByEspnId("800203")).isPresent();
        assertThat(ingestQueueRepository
                        .findByKey("eng.1", currentMonth)
                        .orElseThrow()
                        .consecutiveErrors())
                .isZero();
        assertThat(ingestQueueRepository
                        .findByKey("esp.1", currentMonth)
                        .orElseThrow()
                        .consecutiveErrors())
                .isZero();
        assertThat(ingestQueueRepository
                        .findByKey("fra.1", currentMonth)
                        .orElseThrow()
                        .consecutiveErrors())
                .isZero();
    }

    @Test
    void upstreamBreakersAndNonRetryableErrorsAreIsolated() {
        // Part A: repeated non-retryable 403s never retry and never trip the espn breaker
        setActiveCompetitions("eng.1", "eng.2", "esp.1", "fra.1", "ger.1", "ita.1");
        WIREMOCK.stubFor(get(urlPathMatching("/apis/site/v2/sports/soccer/.*/scoreboard"))
                .willReturn(aResponse().withStatus(403)));

        SweepTickSummary forbiddenSummary = sweepOrchestrator.runSweepTick(sweepPolicy(6));
        CircuitBreaker espnBreaker = circuitBreakerRegistry.circuitBreaker("espn");

        assertThat(forbiddenSummary.processed()).isEqualTo(6);
        assertThat(forbiddenSummary.failed()).isEqualTo(6);
        assertThat(forbiddenSummary.abortedByUpstream()).isFalse();
        WIREMOCK.verify(6, getRequestedFor(urlPathMatching("/apis/site/v2/sports/soccer/.*/scoreboard")));
        assertThat(espnBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(espnBreaker.getMetrics().getNumberOfFailedCalls()).isZero();

        // Part B: tripping espn to OPEN leaves photon geocoding completely unaffected
        resetState();
        setActiveCompetitions("eng.1", "esp.1", "fra.1");
        WIREMOCK.stubFor(get(urlPathMatching("/apis/site/v2/sports/soccer/.*/scoreboard"))
                .willReturn(aResponse().withStatus(503)));

        sweepOrchestrator.runSweepTick(sweepPolicy(3));
        assertThat(espnBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        String emiratesKey = VenueKey.from("Emirates Stadium", "London", "England");
        venueRepository.upsert(
                new Venue(emiratesKey, "Emirates Stadium", "London", "England", null, null, null, null, 0, null, null));

        WIREMOCK.stubFor(get(urlPathEqualTo("/api"))
                .withQueryParam("q", equalTo("Emirates Stadium, London, England"))
                .withQueryParam("limit", equalTo("1"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(photonGeoJson(-0.1084, 51.55504))));

        VenueGeocodingSummary geocodeSummary = venueGeocodingService.geocodePendingVenues(10, 5);
        CircuitBreaker photonBreaker = circuitBreakerRegistry.circuitBreaker("photon");

        assertThat(geocodeSummary).isEqualTo(new VenueGeocodingSummary(1, 1));
        assertThat(photonBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        Venue geocoded = venueRepository.findByVenueKey(emiratesKey).orElseThrow();
        assertThat(geocoded.lat()).isEqualTo(51.55504);
        assertThat(geocoded.lng()).isEqualTo(-0.1084);
        assertThat(geocoded.precision()).isEqualTo(VenuePrecision.STADIUM);
        assertThat(geocoded.geocodeAttempts()).isEqualTo(1);
    }

    @Test
    void actuatorHealthReportsOpenCircuitBreakerWithoutMarkingApplicationDown() throws Exception {
        setActiveCompetitions("eng.1", "esp.1", "fra.1");
        WIREMOCK.stubFor(get(urlPathMatching("/apis/site/v2/sports/soccer/.*/scoreboard"))
                .willReturn(aResponse().withStatus(503)));

        sweepOrchestrator.runSweepTick(sweepPolicy(3));
        assertThat(circuitBreakerRegistry.circuitBreaker("espn").getState()).isEqualTo(CircuitBreaker.State.OPEN);

        ResponseEntity<String> response = restTemplate.getForEntity("/actuator/health", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode root = objectMapper.readTree(response.getBody());
        assertThat(root.path("status").asText()).isEqualTo("UP");

        JsonNode cbDetails = root.path("components").path("circuitBreakers").path("details");
        assertThat(cbDetails.path("espn").path("status").asText())
                .as("health body: %s", response.getBody())
                .isEqualTo("CIRCUIT_OPEN");
        assertThat(cbDetails.path("espn").path("details").path("state").asText())
                .isEqualTo("OPEN");
        assertThat(cbDetails.path("photon").path("status").asText()).isEqualTo("UP");
        assertThat(cbDetails.path("photon").path("details").path("state").asText())
                .isEqualTo("CLOSED");
    }

    private static SweepPolicy sweepPolicy(int batchSize) {
        return new SweepPolicy(
                batchSize,
                0,
                Duration.ofHours(3),
                Duration.ofHours(12),
                Duration.ofHours(24),
                Duration.ofMinutes(15),
                Duration.ofHours(6));
    }

    private void setActiveCompetitions(String... slugs) {
        jdbcClient.sql("UPDATE catalog.competitions SET active = FALSE").update();
        jdbcClient
                .sql("UPDATE catalog.competitions SET active = TRUE WHERE slug IN (:slugs)")
                .param("slugs", List.of(slugs))
                .update();
    }

    private void makeAllQueueItemsDueNow() {
        OffsetDateTime past = OffsetDateTime.ofInstant(clock.instant().minusSeconds(60), ZoneOffset.UTC);
        jdbcClient
                .sql("UPDATE ingest.ingest_queue SET next_due_at = :past")
                .param("past", past)
                .update();
    }

    private void seedLiveFixture(String competitionSlug, String fixtureId) {
        teamRepository.upsert(new Team("359", "Arsenal", "Arsenal", "ARS", null, null, 0, null));
        teamRepository.upsert(new Team("363", "Chelsea", "Chelsea", "CHE", null, null, 0, null));
        String venueKey = VenueKey.from("Emirates Stadium", "London", "England");
        venueRepository.upsert(
                new Venue(venueKey, "Emirates Stadium", "London", "England", null, null, null, null, 0, null, null));

        Instant now = clock.instant();
        Instant kickoff = now.minus(Duration.ofMinutes(30));
        fixtureRepository.upsert(new Fixture(
                fixtureId,
                competitionSlug,
                "359",
                "363",
                venueKey,
                kickoff,
                true,
                false,
                FixtureStatusState.IN,
                "STATUS_IN_PROGRESS",
                "45'",
                1,
                0,
                "https://example.test/fx/" + fixtureId,
                now,
                now));
    }

    private void stubScoreboardOk(String slug, String fixtureId) {
        WIREMOCK.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/" + slug + "/scoreboard"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(singleFixtureScoreboardJson(slug, fixtureId))));
    }

    private static void awaitBreakerState(CircuitBreaker breaker, CircuitBreaker.State expected, Duration timeout)
            throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (breaker.getState() == expected) {
                return;
            }
            Thread.sleep(25);
        }
        assertThat(breaker.getState()).isEqualTo(expected);
    }

    private static String singleFixtureScoreboardJson(String slug, String fixtureId) {
        return """
                {
                  "leagues": [{ "slug": "%s" }],
                  "events": [
                    {
                      "id": "%s",
                      "date": "2026-12-28T15:00Z",
                      "status": {
                        "type": {
                          "name": "STATUS_SCHEDULED",
                          "state": "pre",
                          "shortDetail": "Mon, Dec 28 at 3:00 PM GMT"
                        }
                      },
                      "links": [{ "rel": ["summary", "desktop", "event"], "href": "https://example.test/fx/%s" }],
                      "competitions": [{
                        "date": "2026-12-28T15:00Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": {
                          "fullName": "Emirates Stadium",
                          "address": { "city": "London", "country": "England" }
                        },
                        "competitors": [
                          {
                            "homeAway": "home",
                            "score": "0",
                            "team": {
                              "id": "359",
                              "displayName": "Arsenal",
                              "shortDisplayName": "Arsenal",
                              "abbreviation": "ARS"
                            }
                          },
                          {
                            "homeAway": "away",
                            "score": "0",
                            "team": {
                              "id": "363",
                              "displayName": "Chelsea",
                              "shortDisplayName": "Chelsea",
                              "abbreviation": "CHE"
                            }
                          }
                        ]
                      }]
                    }
                  ]
                }
                """
                .formatted(slug, fixtureId, fixtureId);
    }

    private static String photonGeoJson(double lng, double lat) {
        return """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "geometry": {
                        "type": "Point",
                        "coordinates": [%s, %s]
                      },
                      "properties": {
                        "name": "Emirates Stadium",
                        "city": "London",
                        "country": "England"
                      }
                    }
                  ]
                }
                """
                .formatted(lng, lat);
    }
}
