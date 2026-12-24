package com.footyplanner;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.footyplanner.catalog.domain.Competition;
import com.footyplanner.catalog.domain.CompetitionRepository;
import com.footyplanner.catalog.domain.Fixture;
import com.footyplanner.catalog.domain.FixtureChange;
import com.footyplanner.catalog.domain.FixtureChangeRepository;
import com.footyplanner.catalog.domain.FixtureChangeType;
import com.footyplanner.catalog.domain.FixtureRepository;
import com.footyplanner.catalog.domain.FixtureStatusState;
import com.footyplanner.catalog.domain.Team;
import com.footyplanner.catalog.domain.TeamRepository;
import com.footyplanner.catalog.domain.Venue;
import com.footyplanner.catalog.domain.VenueKey;
import com.footyplanner.catalog.domain.VenuePrecision;
import com.footyplanner.catalog.domain.VenueRepository;
import com.footyplanner.catalog.domain.VenueSource;
import com.footyplanner.ingest.application.CrestSyncService;
import com.footyplanner.ingest.application.ScoreboardIngestionService;
import com.footyplanner.ingest.application.VenueGeocodingService;
import com.footyplanner.ingest.domain.CatalogSyncResult;
import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.CrestSyncSummary;
import com.footyplanner.ingest.domain.IngestRun;
import com.footyplanner.ingest.domain.IngestRunRepository;
import com.footyplanner.ingest.domain.IngestRunStatus;
import com.footyplanner.ingest.domain.IngestRunType;
import com.footyplanner.ingest.domain.UpstreamClientException;
import com.footyplanner.ingest.domain.VenueGeocodingSummary;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.S3Object;

@Tag("integration")
@Import(PostgresTestcontainersConfig.class)
@SpringBootTest
@Testcontainers
class IngestionPipelineEndToEndIntegrationTest {

    private static final String BUCKET = "footyplanner-crests";
    private static final String CACHE_CONTROL = "public, max-age=604800";
    private static final byte[] PNG_BYTES = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private static final LocalDate WINDOW_FROM = LocalDate.of(2026, 11, 1);
    private static final LocalDate WINDOW_TO = LocalDate.of(2026, 11, 30);

    @Container
    static final MinIOContainer MINIO =
            new MinIOContainer(DockerImageName.parse("pgsty/minio:latest").asCompatibleSubstituteFor("minio/minio"));

    @RegisterExtension
    static final WireMockExtension WIREMOCK = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void overrideExternalEndpoints(DynamicPropertyRegistry registry) {
        registry.add("ingest.espn.base-url", WIREMOCK::baseUrl);
        registry.add("ingest.photon.base-url", WIREMOCK::baseUrl);
        registry.add("ingest.crests.storage.endpoint", MINIO::getS3URL);
        registry.add("ingest.crests.storage.access-key", MINIO::getUserName);
        registry.add("ingest.crests.storage.secret-key", MINIO::getPassword);
        registry.add("ingest.crests.storage.bucket", () -> BUCKET);
    }

    @Autowired
    private ScoreboardIngestionService scoreboardIngestionService;

    @Autowired
    private VenueGeocodingService venueGeocodingService;

    @Autowired
    private CrestSyncService crestSyncService;

    @Autowired
    private CompetitionRepository competitionRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private FixtureRepository fixtureRepository;

    @Autowired
    private FixtureChangeRepository fixtureChangeRepository;

    @Autowired
    private IngestRunRepository ingestRunRepository;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeAll
    static void ensureContainersStarted() {
        assertThat(MINIO.isRunning()).isTrue();
    }

    @BeforeEach
    void resetState() {
        WIREMOCK.resetAll();
        circuitBreakerRegistry.getAllCircuitBreakers().forEach(CircuitBreaker::reset);

        ensureBucketExists();
        clearBucket();

        jdbcClient
                .sql("TRUNCATE catalog.fixture_changes, catalog.fixtures, catalog.venues, catalog.teams, "
                        + "ingest.ingest_runs, ingest.ingest_queue")
                .update();
        jdbcClient
                .sql("UPDATE catalog.competitions SET espn_logo_url = NULL, crest_key = NULL, crest_attempts = 0")
                .update();
    }

    @Test
    void fullPipelineIngestsScoreboardGeocodesVenuesAndSyncsCrestsToMinio() {
        String baseUrl = WIREMOCK.baseUrl();
        stubScoreboard("eng.1", "20261101-20261130", samplePremierLeagueScoreboardJson(baseUrl));
        stubPhotonMatch("Emirates Stadium, London, England", -0.1084, 51.55504);
        stubPhotonMatch("Anfield, Liverpool, England", -2.96097, 53.4309);
        stubCrestPng("/crests/competitions/23.png", PNG_BYTES);
        stubCrestPng("/crests/teams/359.png", PNG_BYTES);
        stubCrestPng("/crests/teams/363.png", PNG_BYTES);
        stubCrestPng("/crests/teams/364.png", PNG_BYTES);

        // Stage 1: Scoreboard ingest (ESPN WireMock -> ingest -> catalog -> Postgres)
        CatalogSyncResult syncResult =
                scoreboardIngestionService.ingestScoreboard(IngestRunType.SWEEP, "eng.1", WINDOW_FROM, WINDOW_TO);

        assertThat(syncResult).isEqualTo(new CatalogSyncResult(2, 0));
        assertThat(countRows("catalog.fixtures")).isEqualTo(2);
        assertThat(countRows("catalog.teams")).isEqualTo(3);
        assertThat(countRows("catalog.venues")).isEqualTo(2);
        assertThat(countRows("catalog.fixture_changes")).isZero();

        String emiratesKey = VenueKey.from("Emirates Stadium", "London", "England");
        String anfieldKey = VenueKey.from("Anfield", "Liverpool", "England");

        Fixture fx1 = fixtureRepository.findByEspnId("700101").orElseThrow();
        assertThat(fx1.competitionSlug()).isEqualTo("eng.1");
        assertThat(fx1.homeTeamId()).isEqualTo("359");
        assertThat(fx1.awayTeamId()).isEqualTo("363");
        assertThat(fx1.venueKey()).isEqualTo(emiratesKey);

        Competition eng1Before = competitionRepository.findBySlug("eng.1").orElseThrow();
        assertThat(eng1Before.espnLogoUrl()).isEqualTo(baseUrl + "/crests/competitions/23.png");
        assertThat(eng1Before.crestKey()).isNull();

        Team arsenalBefore = teamRepository.findByEspnId("359").orElseThrow();
        assertThat(arsenalBefore.espnLogoUrl()).isEqualTo(baseUrl + "/crests/teams/359.png");
        assertThat(arsenalBefore.crestKey()).isNull();

        assertThat(venueRepository.findByVenueKey(emiratesKey).orElseThrow().hasCoordinates())
                .isFalse();
        assertThat(venueRepository.findByVenueKey(anfieldKey).orElseThrow().hasCoordinates())
                .isFalse();

        // Stage 2: Venue geocoding (Photon WireMock -> ingest -> catalog -> PostGIS)
        VenueGeocodingSummary geocodeSummary = venueGeocodingService.geocodePendingVenues(10, 3);

        assertThat(geocodeSummary).isEqualTo(new VenueGeocodingSummary(2, 2));

        Venue emirates = venueRepository.findByVenueKey(emiratesKey).orElseThrow();
        assertThat(emirates.lat()).isEqualTo(51.55504);
        assertThat(emirates.lng()).isEqualTo(-0.1084);
        assertThat(emirates.precision()).isEqualTo(VenuePrecision.STADIUM);
        assertThat(emirates.source()).isEqualTo(VenueSource.PHOTON);
        assertThat(emirates.geocodeAttempts()).isEqualTo(1);

        // Verify PostGIS spatial query finds Emirates within 5 km of London coordinates
        assertThat(venueRepository.findWithinRadius(51.55504, -0.1084, 5_000))
                .extracting(Venue::venueKey)
                .containsExactly(emiratesKey);

        // Stage 3: Crest sync (Crest WireMock -> MinIO S3 -> catalog Postgres)
        CrestSyncSummary crestSummary = crestSyncService.syncPendingCrests(10, 3);

        assertThat(crestSummary).isEqualTo(new CrestSyncSummary(4, 4));

        assertThat(competitionRepository.findBySlug("eng.1").orElseThrow().crestKey())
                .isEqualTo("competitions/eng.1.png");
        assertThat(teamRepository.findByEspnId("359").orElseThrow().crestKey()).isEqualTo("teams/359.png");
        assertThat(teamRepository.findByEspnId("363").orElseThrow().crestKey()).isEqualTo("teams/363.png");
        assertThat(teamRepository.findByEspnId("364").orElseThrow().crestKey()).isEqualTo("teams/364.png");

        assertMinioObject("competitions/eng.1.png", PNG_BYTES, "image/png");
        assertMinioObject("teams/359.png", PNG_BYTES, "image/png");
        assertMinioObject("teams/363.png", PNG_BYTES, "image/png");
        assertMinioObject("teams/364.png", PNG_BYTES, "image/png");

        // Audit trail across all 3 runs (newest first)
        List<IngestRun> runs = ingestRunRepository.findRecent(10);
        assertThat(runs)
                .extracting(
                        IngestRun::runType,
                        IngestRun::status,
                        IngestRun::fixturesUpserted,
                        IngestRun::changesDetected,
                        IngestRun::venuesGeocoded,
                        IngestRun::crestsCopied)
                .containsExactly(
                        tuple(IngestRunType.CREST_SYNC, IngestRunStatus.OK, 0, 0, 0, 4),
                        tuple(IngestRunType.GEOCODE, IngestRunStatus.OK, 0, 0, 2, 0),
                        tuple(IngestRunType.SWEEP, IngestRunStatus.OK, 2, 0, 0, 0));
    }

    @Test
    void realEspnReferenceFixtureRunsFullPipelineOffline() throws IOException {
        String rawReferenceJson = Files.readString(Path.of("../reference-data/espn/eng.1-202611.json"));
        String offlineReferenceJson = rawReferenceJson.replace("https://a.espncdn.com", WIREMOCK.baseUrl());

        stubScoreboard("eng.1", "20261101-20261130", offlineReferenceJson);
        stubPhotonMatch("Anfield, Liverpool, England", -2.96097, 53.4309);
        stubPhotonMatch("Vitality Stadium, Bournemouth, England", -1.83829, 50.73524);
        stubPhotonMatch("Etihad Stadium, Manchester, England", -2.2004, 53.48314);
        stubPhotonMatch("St. James' Park, Newcastle-upon-Tyne, England", -1.62167, 54.97556);
        WIREMOCK.stubFor(get(urlPathMatching("/i/.*"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "image/png")
                        .withBody(PNG_BYTES)));

        CatalogSyncResult syncResult =
                scoreboardIngestionService.ingestScoreboard(IngestRunType.SWEEP, "eng.1", WINDOW_FROM, WINDOW_TO);
        VenueGeocodingSummary geocodeSummary = venueGeocodingService.geocodePendingVenues(10, 3);
        CrestSyncSummary crestSummary = crestSyncService.syncPendingCrests(20, 3);

        assertThat(syncResult).isEqualTo(new CatalogSyncResult(4, 0));
        assertThat(countRows("catalog.fixtures")).isEqualTo(4);
        assertThat(countRows("catalog.teams")).isEqualTo(8);
        assertThat(countRows("catalog.venues")).isEqualTo(4);

        assertThat(geocodeSummary).isEqualTo(new VenueGeocodingSummary(4, 4));
        assertThat(crestSummary).isEqualTo(new CrestSyncSummary(9, 9));

        assertThat(competitionRepository.findBySlug("eng.1").orElseThrow().crestKey())
                .isEqualTo("competitions/eng.1.png");
        assertMinioObject("competitions/eng.1.png", PNG_BYTES, "image/png");
        assertThat(listMinioKeys()).hasSize(9);

        List<IngestRun> runs = ingestRunRepository.findRecent(10);
        assertThat(runs)
                .extracting(IngestRun::runType, IngestRun::status)
                .containsExactly(
                        tuple(IngestRunType.CREST_SYNC, IngestRunStatus.OK),
                        tuple(IngestRunType.GEOCODE, IngestRunStatus.OK),
                        tuple(IngestRunType.SWEEP, IngestRunStatus.OK));
    }

    @Test
    void reIngestTracksFixtureChangesPreservesEnrichmentAndEnrichmentIsIdempotent() {
        String baseUrl = WIREMOCK.baseUrl();
        stubScoreboard("eng.1", "20261101-20261130", samplePremierLeagueScoreboardJson(baseUrl));
        stubPhotonMatch("Emirates Stadium, London, England", -0.1084, 51.55504);
        stubPhotonMatch("Anfield, Liverpool, England", -2.96097, 53.4309);
        stubCrestPng("/crests/competitions/23.png", PNG_BYTES);
        stubCrestPng("/crests/teams/359.png", PNG_BYTES);
        stubCrestPng("/crests/teams/363.png", PNG_BYTES);
        stubCrestPng("/crests/teams/364.png", PNG_BYTES);

        // Initial ingest + full enrichment
        scoreboardIngestionService.ingestScoreboard(IngestRunType.SWEEP, "eng.1", WINDOW_FROM, WINDOW_TO);
        venueGeocodingService.geocodePendingVenues(10, 3);
        crestSyncService.syncPendingCrests(10, 3);

        // Reset WireMock stubs/requests and stub an updated scoreboard:
        // - Fixture 700101: kickoff moved + postponed (2 tracked changes)
        // - Fixture 700102: routine live update PRE -> IN, score 1-0 (0 tracked changes)
        WIREMOCK.resetAll();
        stubScoreboard("eng.1", "20261101-20261130", updatedPremierLeagueScoreboardJson(baseUrl));

        CatalogSyncResult secondSync = scoreboardIngestionService.ingestScoreboard(
                IngestRunType.LIVE_REFRESH, "eng.1", WINDOW_FROM, WINDOW_TO);

        assertThat(secondSync).isEqualTo(new CatalogSyncResult(2, 2));

        List<FixtureChange> fx1Changes = fixtureChangeRepository.findByFixtureEspnId("700101");
        assertThat(fx1Changes)
                .extracting(FixtureChange::changeType, FixtureChange::oldValue, FixtureChange::newValue)
                .containsExactlyInAnyOrder(
                        tuple(
                                FixtureChangeType.KICKOFF_MOVED.dbValue(),
                                "2026-11-07T15:00:00Z",
                                "2026-11-08T19:45:00Z"),
                        tuple(FixtureChangeType.STATUS_CHANGED.dbValue(), "STATUS_SCHEDULED", "STATUS_POSTPONED"));

        Fixture updatedFx2 = fixtureRepository.findByEspnId("700102").orElseThrow();
        assertThat(updatedFx2.statusState()).isEqualTo(FixtureStatusState.IN);
        assertThat(updatedFx2.homeScore()).isEqualTo(1);
        assertThat(updatedFx2.awayScore()).isEqualTo(0);
        assertThat(fixtureChangeRepository.findByFixtureEspnId("700102")).isEmpty();

        // Enrichment data must survive re-ingestion
        String emiratesKey = VenueKey.from("Emirates Stadium", "London", "England");
        Venue emirates = venueRepository.findByVenueKey(emiratesKey).orElseThrow();
        assertThat(emirates.lat()).isEqualTo(51.55504);
        assertThat(emirates.lng()).isEqualTo(-0.1084);
        assertThat(emirates.source()).isEqualTo(VenueSource.PHOTON);
        assertThat(competitionRepository.findBySlug("eng.1").orElseThrow().crestKey())
                .isEqualTo("competitions/eng.1.png");
        assertThat(teamRepository.findByEspnId("359").orElseThrow().crestKey()).isEqualTo("teams/359.png");

        // Re-running enrichment jobs must be a no-op with 0 upstream HTTP calls
        assertThat(venueGeocodingService.geocodePendingVenues(10, 3)).isEqualTo(new VenueGeocodingSummary(0, 0));
        assertThat(crestSyncService.syncPendingCrests(10, 3)).isEqualTo(new CrestSyncSummary(0, 0));
        WIREMOCK.verify(0, getRequestedFor(urlPathEqualTo("/api")));
        WIREMOCK.verify(0, getRequestedFor(urlPathMatching("/crests/.*")));
    }

    @Test
    void seededVenueOverrideMaterializesOnIngestAndSkipsPhotonGeocoding() {
        String baseUrl = WIREMOCK.baseUrl();
        // Villarreal's Estadio de la Cerámica is seeded in V3 venue_overrides; San Mamés is not.
        String laLigaJson =
                """
                {
                  "leagues": [{
                    "slug": "esp.1",
                    "logos": [{ "href": "%s/crests/competitions/15.png" }]
                  }],
                  "events": [
                    {
                      "id": "800101",
                      "date": "2026-11-07T15:00Z",
                      "status": { "type": { "name": "STATUS_SCHEDULED", "state": "pre", "shortDetail": "Sat" } },
                      "competitions": [{
                        "date": "2026-11-07T15:00Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": {
                          "fullName": "Estadio de la Cerámica",
                          "address": { "city": "Villarreal", "country": "Spain" }
                        },
                        "competitors": [
                          { "homeAway": "home", "team": { "id": "102", "displayName": "Villarreal", "shortDisplayName": "Villarreal", "abbreviation": "VIL", "logo": "%s/crests/teams/102.png" } },
                          { "homeAway": "away", "team": { "id": "93", "displayName": "Athletic Club", "shortDisplayName": "Athletic", "abbreviation": "ATH", "logo": "%s/crests/teams/93.png" } }
                        ]
                      }]
                    },
                    {
                      "id": "800102",
                      "date": "2026-11-08T18:00Z",
                      "status": { "type": { "name": "STATUS_SCHEDULED", "state": "pre", "shortDetail": "Sun" } },
                      "competitions": [{
                        "date": "2026-11-08T18:00Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": {
                          "fullName": "San Mamés",
                          "address": { "city": "Bilbao", "country": "Spain" }
                        },
                        "competitors": [
                          { "homeAway": "home", "team": { "id": "93", "displayName": "Athletic Club", "shortDisplayName": "Athletic", "abbreviation": "ATH", "logo": "%s/crests/teams/93.png" } },
                          { "homeAway": "away", "team": { "id": "102", "displayName": "Villarreal", "shortDisplayName": "Villarreal", "abbreviation": "VIL", "logo": "%s/crests/teams/102.png" } }
                        ]
                      }]
                    }
                  ]
                }
                """
                        .formatted(baseUrl, baseUrl, baseUrl, baseUrl, baseUrl);

        stubScoreboard("esp.1", "20261101-20261130", laLigaJson);
        stubPhotonMatch("San Mamés, Bilbao, Spain", -2.94934, 43.26417);

        scoreboardIngestionService.ingestScoreboard(IngestRunType.SWEEP, "esp.1", WINDOW_FROM, WINDOW_TO);

        String villarrealKey = VenueKey.from("Estadio de la Cerámica", "Villarreal", "Spain");
        String sanMamesKey = VenueKey.from("San Mamés", "Bilbao", "Spain");

        Venue villarreal = venueRepository.findByVenueKey(villarrealKey).orElseThrow();
        assertThat(villarreal.lat()).isEqualTo(39.94417);
        assertThat(villarreal.lng()).isEqualTo(-0.10361);
        assertThat(villarreal.source()).isEqualTo(VenueSource.OVERRIDE);
        assertThat(villarreal.precision()).isEqualTo(VenuePrecision.STADIUM);
        assertThat(venueRepository.findByVenueKey(sanMamesKey).orElseThrow().hasCoordinates())
                .isFalse();

        VenueGeocodingSummary summary = venueGeocodingService.geocodePendingVenues(10, 3);

        assertThat(summary).isEqualTo(new VenueGeocodingSummary(1, 1));
        assertThat(venueRepository.findByVenueKey(sanMamesKey).orElseThrow().source())
                .isEqualTo(VenueSource.PHOTON);
        assertThat(venueRepository.findByVenueKey(villarrealKey).orElseThrow().source())
                .isEqualTo(VenueSource.OVERRIDE);

        // Photon was called ONLY once (for San Mamés) and never for the overridden Villarreal venue
        WIREMOCK.verify(1, getRequestedFor(urlPathEqualTo("/api")));
    }

    @Test
    void espnUpstreamFailureRecordsErrorAuditRowAndLeavesCatalogUntouched() {
        WIREMOCK.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/eng.1/scoreboard"))
                .withQueryParam("dates", equalTo("20261101-20261130"))
                .willReturn(aResponse().withStatus(503).withBody("upstream unavailable")));

        assertThatThrownBy(() -> scoreboardIngestionService.ingestScoreboard(
                        IngestRunType.SWEEP, "eng.1", WINDOW_FROM, WINDOW_TO))
                .isInstanceOf(UpstreamClientException.class);

        assertThat(countRows("catalog.fixtures")).isZero();
        assertThat(countRows("catalog.teams")).isZero();
        assertThat(countRows("catalog.venues")).isZero();
        assertThat(countRows("catalog.fixture_changes")).isZero();

        List<IngestRun> runs = ingestRunRepository.findRecent(10);
        assertThat(runs).hasSize(1);
        IngestRun errorRun = runs.getFirst();
        assertThat(errorRun.runType()).isEqualTo(IngestRunType.SWEEP);
        assertThat(errorRun.status()).isEqualTo(IngestRunStatus.ERROR);
        assertThat(errorRun.finishedAt()).isNotNull();
        assertThat(errorRun.errorMessage()).contains("503");
    }

    @Test
    void geocodeMidBatchFailureCommitsSucceededVenueAndRecordsErrorAuditRow() {
        String baseUrl = WIREMOCK.baseUrl();
        // Both venues inserted in one transaction -> same updated_at -> ordered by venue_key ASC:
        // "alpha arena|london|england" before "zeta park|manchester|england".
        String json =
                """
                {
                  "leagues": [{ "slug": "eng.1", "logos": [{ "href": "%s/crests/competitions/23.png" }] }],
                  "events": [
                    {
                      "id": "900101",
                      "date": "2026-11-07T15:00Z",
                      "status": { "type": { "name": "STATUS_SCHEDULED", "state": "pre", "shortDetail": "Sat" } },
                      "competitions": [{
                        "date": "2026-11-07T15:00Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": { "fullName": "Alpha Arena", "address": { "city": "London", "country": "England" } },
                        "competitors": [
                          { "homeAway": "home", "team": { "id": "359", "displayName": "Arsenal", "shortDisplayName": "Arsenal", "abbreviation": "ARS" } },
                          { "homeAway": "away", "team": { "id": "363", "displayName": "Chelsea", "shortDisplayName": "Chelsea", "abbreviation": "CHE" } }
                        ]
                      }]
                    },
                    {
                      "id": "900102",
                      "date": "2026-11-08T15:00Z",
                      "status": { "type": { "name": "STATUS_SCHEDULED", "state": "pre", "shortDetail": "Sun" } },
                      "competitions": [{
                        "date": "2026-11-08T15:00Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": { "fullName": "Zeta Park", "address": { "city": "Manchester", "country": "England" } },
                        "competitors": [
                          { "homeAway": "home", "team": { "id": "363", "displayName": "Chelsea", "shortDisplayName": "Chelsea", "abbreviation": "CHE" } },
                          { "homeAway": "away", "team": { "id": "359", "displayName": "Arsenal", "shortDisplayName": "Arsenal", "abbreviation": "ARS" } }
                        ]
                      }]
                    }
                  ]
                }
                """
                        .formatted(baseUrl);

        stubScoreboard("eng.1", "20261101-20261130", json);
        scoreboardIngestionService.ingestScoreboard(IngestRunType.SWEEP, "eng.1", WINDOW_FROM, WINDOW_TO);

        stubPhotonMatch("Alpha Arena, London, England", -0.1084, 51.55504);
        WIREMOCK.stubFor(get(urlPathEqualTo("/api"))
                .withQueryParam("q", equalTo("Zeta Park, Manchester, England"))
                .withQueryParam("limit", equalTo("1"))
                .willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> venueGeocodingService.geocodePendingVenues(10, 3))
                .isInstanceOf(UpstreamClientException.class);

        // Venue 1's per-item transaction remained committed; Venue 2 stayed ungeocoded
        Venue alpha = venueRepository
                .findByVenueKey(VenueKey.from("Alpha Arena", "London", "England"))
                .orElseThrow();
        assertThat(alpha.hasCoordinates()).isTrue();
        assertThat(alpha.source()).isEqualTo(VenueSource.PHOTON);

        Venue zeta = venueRepository
                .findByVenueKey(VenueKey.from("Zeta Park", "Manchester", "England"))
                .orElseThrow();
        assertThat(zeta.hasCoordinates()).isFalse();
        assertThat(zeta.geocodeAttempts()).isZero();

        IngestRun geocodeRun = ingestRunRepository.findRecent(1).getFirst();
        assertThat(geocodeRun.runType()).isEqualTo(IngestRunType.GEOCODE);
        assertThat(geocodeRun.status()).isEqualTo(IngestRunStatus.ERROR);
        assertThat(geocodeRun.venuesGeocoded()).isEqualTo(1);
        assertThat(geocodeRun.errorMessage()).contains("503");
    }

    @Test
    void crestSyncContinuesPastNonRetryableMissAndCommitsBeforeRetryableFailure() {
        String baseUrl = WIREMOCK.baseUrl();
        // Order of pending crests: competition eng.1 first, then team "100", then team "200" (espn_id ASC).
        String json =
                """
                {
                  "leagues": [{ "slug": "eng.1", "logos": [{ "href": "%s/crests/competitions/23.png" }] }],
                  "events": [
                    {
                      "id": "950101",
                      "date": "2026-11-07T15:00Z",
                      "status": { "type": { "name": "STATUS_SCHEDULED", "state": "pre", "shortDetail": "Sat" } },
                      "competitions": [{
                        "date": "2026-11-07T15:00Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "competitors": [
                          { "homeAway": "home", "team": { "id": "100", "displayName": "Missing Crest FC", "shortDisplayName": "Missing", "abbreviation": "MIS", "logo": "%s/crests/teams/100.png" } },
                          { "homeAway": "away", "team": { "id": "200", "displayName": "Retryable Error FC", "shortDisplayName": "Retry", "abbreviation": "RET", "logo": "%s/crests/teams/200.png" } }
                        ]
                      }]
                    }
                  ]
                }
                """
                        .formatted(baseUrl, baseUrl, baseUrl);

        stubScoreboard("eng.1", "20261101-20261130", json);
        scoreboardIngestionService.ingestScoreboard(IngestRunType.SWEEP, "eng.1", WINDOW_FROM, WINDOW_TO);

        // 1) Competition crest succeeds -> uploaded to MinIO + Postgres updated
        stubCrestPng("/crests/competitions/23.png", PNG_BYTES);
        // 2) Team 100 returns 404 (non-retryable miss) -> increments crest_attempts and continues batch
        WIREMOCK.stubFor(
                get(urlEqualTo("/crests/teams/100.png")).willReturn(aResponse().withStatus(404)));
        // 3) Team 200 returns 503 (retryable) -> aborts batch and records ERROR audit row
        WIREMOCK.stubFor(
                get(urlEqualTo("/crests/teams/200.png")).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> crestSyncService.syncPendingCrests(10, 3))
                .isInstanceOf(CrestDownloadException.class)
                .hasMessageContaining("503");

        // Item 1 stayed committed in Postgres and MinIO
        Competition eng1 = competitionRepository.findBySlug("eng.1").orElseThrow();
        assertThat(eng1.crestKey()).isEqualTo("competitions/eng.1.png");
        assertThat(eng1.crestAttempts()).isEqualTo(1);
        assertMinioObject("competitions/eng.1.png", PNG_BYTES, "image/png");
        assertThat(listMinioKeys()).containsExactly("competitions/eng.1.png");

        // Item 2 recorded its non-retryable miss and stayed committed
        Team team100 = teamRepository.findByEspnId("100").orElseThrow();
        assertThat(team100.crestKey()).isNull();
        assertThat(team100.crestAttempts()).isEqualTo(1);

        // Item 3 aborted on retryable error without burning an attempt
        Team team200 = teamRepository.findByEspnId("200").orElseThrow();
        assertThat(team200.crestKey()).isNull();
        assertThat(team200.crestAttempts()).isZero();

        IngestRun crestRun = ingestRunRepository.findRecent(1).getFirst();
        assertThat(crestRun.runType()).isEqualTo(IngestRunType.CREST_SYNC);
        assertThat(crestRun.status()).isEqualTo(IngestRunStatus.ERROR);
        assertThat(crestRun.crestsCopied()).isEqualTo(1);
        assertThat(crestRun.errorMessage()).contains("503");
    }

    // --- WireMock helpers ---

    private static void stubScoreboard(String competitionSlug, String dates, String body) {
        WIREMOCK.stubFor(get(urlPathEqualTo("/apis/site/v2/sports/soccer/" + competitionSlug + "/scoreboard"))
                .withQueryParam("dates", equalTo(dates))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(body)));
    }

    private static void stubPhotonMatch(String query, double lon, double lat) {
        WIREMOCK.stubFor(get(urlPathEqualTo("/api"))
                .withQueryParam("q", equalTo(query))
                .withQueryParam("limit", equalTo("1"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                                """
                                {
                                  "type": "FeatureCollection",
                                  "features": [
                                    {
                                      "type": "Feature",
                                      "geometry": {
                                        "type": "Point",
                                        "coordinates": [%s, %s]
                                      }
                                    }
                                  ]
                                }
                                """
                                        .formatted(lon, lat))));
    }

    private static void stubCrestPng(String path, byte[] bytes) {
        WIREMOCK.stubFor(get(urlEqualTo(path))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "image/png")
                        .withBody(bytes)));
    }

    private static String samplePremierLeagueScoreboardJson(String baseUrl) {
        return """
                {
                  "leagues": [
                    {
                      "slug": "eng.1",
                      "logos": [{ "href": "%s/crests/competitions/23.png" }]
                    }
                  ],
                  "events": [
                    {
                      "id": "700101",
                      "date": "2026-11-07T15:00Z",
                      "status": {
                        "type": {
                          "name": "STATUS_SCHEDULED",
                          "state": "pre",
                          "shortDetail": "Sat, Nov 7 at 3:00 PM GMT"
                        }
                      },
                      "links": [{ "rel": ["summary", "desktop", "event"], "href": "https://example.test/fx/700101" }],
                      "competitions": [{
                        "date": "2026-11-07T15:00Z",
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
                              "abbreviation": "ARS",
                              "logo": "%s/crests/teams/359.png"
                            }
                          },
                          {
                            "homeAway": "away",
                            "score": "0",
                            "team": {
                              "id": "363",
                              "displayName": "Chelsea",
                              "shortDisplayName": "Chelsea",
                              "abbreviation": "CHE",
                              "logo": "%s/crests/teams/363.png"
                            }
                          }
                        ]
                      }]
                    },
                    {
                      "id": "700102",
                      "date": "2026-11-08T16:30Z",
                      "status": {
                        "type": {
                          "name": "STATUS_SCHEDULED",
                          "state": "pre",
                          "shortDetail": "Sun, Nov 8 at 4:30 PM GMT"
                        }
                      },
                      "links": [{ "rel": ["summary", "desktop", "event"], "href": "https://example.test/fx/700102" }],
                      "competitions": [{
                        "date": "2026-11-08T16:30Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": {
                          "fullName": "Anfield",
                          "address": { "city": "Liverpool", "country": "England" }
                        },
                        "competitors": [
                          {
                            "homeAway": "home",
                            "score": "0",
                            "team": {
                              "id": "364",
                              "displayName": "Liverpool",
                              "shortDisplayName": "Liverpool",
                              "abbreviation": "LIV",
                              "logo": "%s/crests/teams/364.png"
                            }
                          },
                          {
                            "homeAway": "away",
                            "score": "0",
                            "team": {
                              "id": "359",
                              "displayName": "Arsenal",
                              "shortDisplayName": "Arsenal",
                              "abbreviation": "ARS",
                              "logo": "%s/crests/teams/359.png"
                            }
                          }
                        ]
                      }]
                    }
                  ]
                }
                """
                .formatted(baseUrl, baseUrl, baseUrl, baseUrl, baseUrl);
    }

    private static String updatedPremierLeagueScoreboardJson(String baseUrl) {
        return """
                {
                  "leagues": [
                    {
                      "slug": "eng.1",
                      "logos": [{ "href": "%s/crests/competitions/23.png" }]
                    }
                  ],
                  "events": [
                    {
                      "id": "700101",
                      "date": "2026-11-08T19:45Z",
                      "status": {
                        "type": {
                          "name": "STATUS_POSTPONED",
                          "state": "post",
                          "shortDetail": "Postponed"
                        }
                      },
                      "links": [{ "rel": ["summary", "desktop", "event"], "href": "https://example.test/fx/700101" }],
                      "competitions": [{
                        "date": "2026-11-08T19:45Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": {
                          "fullName": "Emirates Stadium",
                          "address": { "city": "London", "country": "England" }
                        },
                        "competitors": [
                          {
                            "homeAway": "home",
                            "team": {
                              "id": "359",
                              "displayName": "Arsenal",
                              "shortDisplayName": "Arsenal",
                              "abbreviation": "ARS",
                              "logo": "%s/crests/teams/359.png"
                            }
                          },
                          {
                            "homeAway": "away",
                            "team": {
                              "id": "363",
                              "displayName": "Chelsea",
                              "shortDisplayName": "Chelsea",
                              "abbreviation": "CHE",
                              "logo": "%s/crests/teams/363.png"
                            }
                          }
                        ]
                      }]
                    },
                    {
                      "id": "700102",
                      "date": "2026-11-08T16:30Z",
                      "status": {
                        "type": {
                          "name": "STATUS_FIRST_HALF",
                          "state": "in",
                          "shortDetail": "32'"
                        }
                      },
                      "links": [{ "rel": ["summary", "desktop", "event"], "href": "https://example.test/fx/700102" }],
                      "competitions": [{
                        "date": "2026-11-08T16:30Z",
                        "timeValid": true,
                        "neutralSite": false,
                        "venue": {
                          "fullName": "Anfield",
                          "address": { "city": "Liverpool", "country": "England" }
                        },
                        "competitors": [
                          {
                            "homeAway": "home",
                            "score": "1",
                            "team": {
                              "id": "364",
                              "displayName": "Liverpool",
                              "shortDisplayName": "Liverpool",
                              "abbreviation": "LIV",
                              "logo": "%s/crests/teams/364.png"
                            }
                          },
                          {
                            "homeAway": "away",
                            "score": "0",
                            "team": {
                              "id": "359",
                              "displayName": "Arsenal",
                              "shortDisplayName": "Arsenal",
                              "abbreviation": "ARS",
                              "logo": "%s/crests/teams/359.png"
                            }
                          }
                        ]
                      }]
                    }
                  ]
                }
                """
                .formatted(baseUrl, baseUrl, baseUrl, baseUrl, baseUrl);
    }

    // --- MinIO & DB helpers ---

    private void ensureBucketExists() {
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(BUCKET).build());
        } catch (NoSuchBucketException e) {
            s3Client.createBucket(CreateBucketRequest.builder().bucket(BUCKET).build());
        }
    }

    private void clearBucket() {
        for (String key : listMinioKeys()) {
            s3Client.deleteObject(
                    DeleteObjectRequest.builder().bucket(BUCKET).key(key).build());
        }
    }

    private List<String> listMinioKeys() {
        return s3Client
                .listObjectsV2(ListObjectsV2Request.builder().bucket(BUCKET).build())
                .contents()
                .stream()
                .map(S3Object::key)
                .toList();
    }

    private void assertMinioObject(String key, byte[] expectedBytes, String expectedContentType) {
        ResponseBytes<GetObjectResponse> response = s3Client.getObjectAsBytes(
                GetObjectRequest.builder().bucket(BUCKET).key(key).build());
        assertThat(response.asByteArray()).isEqualTo(expectedBytes);
        assertThat(response.response().contentType()).isEqualTo(expectedContentType);
        assertThat(response.response().cacheControl()).isEqualTo(CACHE_CONTROL);
    }

    private long countRows(String table) {
        return jdbcClient.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
