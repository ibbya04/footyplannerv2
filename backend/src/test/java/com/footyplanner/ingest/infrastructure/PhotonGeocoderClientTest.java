package com.footyplanner.ingest.infrastructure;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.ingest.domain.GeoPoint;
import com.footyplanner.ingest.domain.GeocodePrecision;
import com.footyplanner.ingest.domain.GeocodeResult;
import com.footyplanner.ingest.domain.UpstreamClientException;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

class PhotonGeocoderClientTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private PhotonGeocoderClient client;

    @BeforeEach
    void setUp() {
        IngestHttpProperties properties = new IngestHttpProperties(
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                Duration.ofSeconds(1),
                Duration.ofMillis(500),
                "FootyPlanner-Test/2.0");
        RestClient restClient = new IngestHttpConfig().photonRestClient(RestClient.builder(), properties);
        client = new PhotonGeocoderClient(restClient, TestUpstreamResilience.singleAttempt());
    }

    @Test
    void geocodesStadiumAndFlipsGeoJsonLonLatOrder() {
        wireMock.stubFor(
                get(urlPathEqualTo("/api"))
                        .withQueryParam("q", equalTo("Anfield, Liverpool, England"))
                        .withQueryParam("limit", equalTo("1"))
                        .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                        .willReturn(
                                aResponse()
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
                                        "coordinates": [-2.96097, 53.4309]
                                      }
                                    }
                                  ]
                                }
                                """)));

        Optional<GeocodeResult> result = client.geocode("Anfield", "Liverpool", "England");

        assertThat(result).contains(new GeocodeResult(new GeoPoint(53.4309, -2.96097), GeocodePrecision.STADIUM));
    }

    @Test
    void fallsBackToCityPrecisionWhenStadiumNotFound() {
        wireMock.stubFor(
                get(urlPathEqualTo("/api"))
                        .withQueryParam("q", equalTo("Missing Ground, Coventry, England"))
                        .withQueryParam("limit", equalTo("1"))
                        .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
                                {
                                  "type": "FeatureCollection",
                                  "features": []
                                }
                                """)));

        wireMock.stubFor(
                get(urlPathEqualTo("/api"))
                        .withQueryParam("q", equalTo("Coventry, England"))
                        .withQueryParam("limit", equalTo("1"))
                        .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                        .willReturn(
                                aResponse()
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
                                        "coordinates": [-1.51048, 52.40818]
                                      }
                                    }
                                  ]
                                }
                                """)));

        Optional<GeocodeResult> result = client.geocode("Missing Ground", "Coventry", "England");

        assertThat(result).contains(new GeocodeResult(new GeoPoint(52.40818, -1.51048), GeocodePrecision.CITY));
    }

    @Test
    void returnsEmptyWhenBothQueriesHaveNoFeatures() {
        wireMock.stubFor(
                get(urlPathEqualTo("/api"))
                        .withQueryParam("limit", equalTo("1"))
                        .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                        .willReturn(
                                aResponse()
                                        .withStatus(200)
                                        .withHeader("Content-Type", "application/json")
                                        .withBody(
                                                """
                                {
                                  "type": "FeatureCollection",
                                  "features": []
                                }
                                """)));

        Optional<GeocodeResult> result = client.geocode("Anfield", "Liverpool", "England");

        assertThat(result).isEmpty();
    }

    @Test
    void throwsNonRetryableExceptionOn403() {
        wireMock.stubFor(get(urlPathEqualTo("/api"))
                .withQueryParam("q", equalTo("Anfield, Liverpool, England"))
                .withQueryParam("limit", equalTo("1"))
                .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                .willReturn(aResponse().withStatus(403)));

        assertThatThrownBy(() -> client.geocode("Anfield", "Liverpool", "England"))
                .isInstanceOf(UpstreamClientException.class)
                .hasMessageContaining("403")
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(false);
    }

    @Test
    void throwsRetryableExceptionOn503AndTimeout() {
        wireMock.stubFor(get(urlPathEqualTo("/api"))
                .withQueryParam("q", equalTo("Anfield, Liverpool, England"))
                .withQueryParam("limit", equalTo("1"))
                .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                .willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> client.geocode("Anfield", "Liverpool", "England"))
                .isInstanceOf(UpstreamClientException.class)
                .hasMessageContaining("503")
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(true);

        wireMock.stubFor(get(urlPathEqualTo("/api"))
                .withQueryParam("q", equalTo("Old Trafford, Manchester, England"))
                .withQueryParam("limit", equalTo("1"))
                .withHeader("User-Agent", equalTo("FootyPlanner-Test/2.0"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withFixedDelay(1500)
                        .withBody("{\"type\":\"FeatureCollection\",\"features\":[]}")));

        assertThatThrownBy(() -> client.geocode("Old Trafford", "Manchester", "England"))
                .isInstanceOf(UpstreamClientException.class)
                .extracting(e -> ((UpstreamClientException) e).isRetryable())
                .isEqualTo(true);
    }

    @Test
    void retriesTransient503PerHttpQueryThroughResilienceLayer() {
        IngestHttpProperties properties = new IngestHttpProperties(
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                new IngestHttpProperties.ClientProperties(wireMock.baseUrl()),
                Duration.ofSeconds(1),
                Duration.ofMillis(500),
                "FootyPlanner-Test/2.0");
        RestClient restClient = new IngestHttpConfig().photonRestClient(RestClient.builder(), properties);
        PhotonGeocoderClient retryingClient =
                new PhotonGeocoderClient(restClient, TestUpstreamResilience.fastRetries(3));

        wireMock.stubFor(get(urlPathEqualTo("/api"))
                .withQueryParam("q", equalTo("Anfield, Liverpool, England"))
                .inScenario("photon-retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("recovered"));

        wireMock.stubFor(
                get(urlPathEqualTo("/api"))
                        .withQueryParam("q", equalTo("Anfield, Liverpool, England"))
                        .inScenario("photon-retry")
                        .whenScenarioStateIs("recovered")
                        .willReturn(
                                aResponse()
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
                                        "coordinates": [-2.96097, 53.4309]
                                      }
                                    }
                                  ]
                                }
                                """)));

        Optional<GeocodeResult> result = retryingClient.geocode("Anfield", "Liverpool", "England");

        assertThat(result).contains(new GeocodeResult(new GeoPoint(53.4309, -2.96097), GeocodePrecision.STADIUM));
        wireMock.verify(
                2, getRequestedFor(urlPathEqualTo("/api")).withQueryParam("q", equalTo("Anfield, Liverpool, England")));
    }
}
