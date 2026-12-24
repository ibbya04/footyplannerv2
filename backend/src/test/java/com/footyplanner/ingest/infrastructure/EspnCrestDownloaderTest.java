package com.footyplanner.ingest.infrastructure;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.DownloadedCrest;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.net.http.HttpClient;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class EspnCrestDownloaderTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private EspnCrestDownloader downloader;

    @BeforeEach
    void setUp() {
        HttpClient httpClient =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(500));

        RestClient restClient = RestClient.builder().requestFactory(factory).build();
        downloader = new EspnCrestDownloader(restClient, TestUpstreamResilience.singleAttempt());
    }

    @ParameterizedTest
    @CsvSource({
        "image/png, image/png, png",
        "image/png; charset=utf-8, image/png, png",
        "image/webp, image/webp, webp",
        "image/jpeg, image/jpeg, jpg",
        "image/svg+xml, image/svg+xml, svg"
    })
    void downloadsSupportedImageTypesAndMapsCanonicalExtension(
            String responseContentType, String expectedMime, String expectedExtension) {
        byte[] payload = new byte[] {1, 2, 3, 4, 5};
        wireMock.stubFor(get(urlEqualTo("/crest"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", responseContentType)
                        .withBody(payload)));

        DownloadedCrest result = downloader.download(wireMock.baseUrl() + "/crest");

        assertThat(result.content()).isEqualTo(payload);
        assertThat(result.contentType()).isEqualTo(expectedMime);
        assertThat(result.extension()).isEqualTo(expectedExtension);
    }

    @Test
    void rejectsHtml200OkSoftErrorAsNonRetryable() {
        wireMock.stubFor(get(urlEqualTo("/waf"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/html")
                        .withBody("<html>Access Denied</html>")));

        assertThatThrownBy(() -> downloader.download(wireMock.baseUrl() + "/waf"))
                .isInstanceOf(CrestDownloadException.class)
                .hasMessageContaining("Unsupported crest Content-Type")
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(false);
    }

    @Test
    void rejectsMissingContentTypeAsNonRetryable() {
        wireMock.stubFor(get(urlEqualTo("/no-mime"))
                .willReturn(aResponse().withStatus(200).withBody(new byte[] {1, 2, 3})));

        assertThatThrownBy(() -> downloader.download(wireMock.baseUrl() + "/no-mime"))
                .isInstanceOf(CrestDownloadException.class)
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(false);
    }

    @Test
    void rejectsEmptyBodyAsNonRetryable() {
        wireMock.stubFor(get(urlEqualTo("/empty.png"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "image/png")
                        .withBody(new byte[0])));

        assertThatThrownBy(() -> downloader.download(wireMock.baseUrl() + "/empty.png"))
                .isInstanceOf(CrestDownloadException.class)
                .hasMessageContaining("empty")
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(false);
    }

    @Test
    void rejectsOversizedPayloadAsNonRetryable() {
        byte[] oversized = new byte[EspnCrestDownloader.MAX_BYTES + 1];
        wireMock.stubFor(get(urlEqualTo("/huge.png"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "image/png")
                        .withBody(oversized)));

        assertThatThrownBy(() -> downloader.download(wireMock.baseUrl() + "/huge.png"))
                .isInstanceOf(CrestDownloadException.class)
                .hasMessageContaining("exceeded max size")
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(false);
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 404})
    void classifiesClientErrorsAsNonRetryable(int status) {
        wireMock.stubFor(get(urlEqualTo("/missing.png")).willReturn(aResponse().withStatus(status)));

        assertThatThrownBy(() -> downloader.download(wireMock.baseUrl() + "/missing.png"))
                .isInstanceOf(CrestDownloadException.class)
                .hasMessageContaining("HTTP " + status)
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(false);
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 503})
    void classifiesRateLimitAndServerErrorsAsRetryable(int status) {
        wireMock.stubFor(get(urlEqualTo("/flaky.png")).willReturn(aResponse().withStatus(status)));

        assertThatThrownBy(() -> downloader.download(wireMock.baseUrl() + "/flaky.png"))
                .isInstanceOf(CrestDownloadException.class)
                .hasMessageContaining("HTTP " + status)
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(true);
    }

    @Test
    void classifiesTimeoutAsRetryable() {
        wireMock.stubFor(get(urlEqualTo("/slow.png"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "image/png")
                        .withBody(new byte[] {1, 2, 3})
                        .withFixedDelay(1_500)));

        assertThatThrownBy(() -> downloader.download(wireMock.baseUrl() + "/slow.png"))
                .isInstanceOf(CrestDownloadException.class)
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(true);
    }

    @Test
    void rejectsBlankUrlFailFast() {
        assertThatThrownBy(() -> downloader.download(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> downloader.download("   ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void retriesTransient503AndDoesNotRetry404() {
        HttpClient httpClient =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(500));
        RestClient restClient = RestClient.builder().requestFactory(factory).build();
        EspnCrestDownloader retryingDownloader =
                new EspnCrestDownloader(restClient, TestUpstreamResilience.fastRetries(3));

        byte[] payload = new byte[] {1, 2, 3};
        wireMock.stubFor(get(urlEqualTo("/flaky-crest.png"))
                .inScenario("crest-retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("recovered"));
        wireMock.stubFor(get(urlEqualTo("/flaky-crest.png"))
                .inScenario("crest-retry")
                .whenScenarioStateIs("recovered")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "image/png")
                        .withBody(payload)));

        DownloadedCrest downloaded = retryingDownloader.download(wireMock.baseUrl() + "/flaky-crest.png");
        assertThat(downloaded.content()).isEqualTo(payload);
        wireMock.verify(2, getRequestedFor(urlEqualTo("/flaky-crest.png")));

        wireMock.stubFor(
                get(urlEqualTo("/missing-crest.png")).willReturn(aResponse().withStatus(404)));
        assertThatThrownBy(() -> retryingDownloader.download(wireMock.baseUrl() + "/missing-crest.png"))
                .isInstanceOf(CrestDownloadException.class)
                .extracting(e -> ((CrestDownloadException) e).isRetryable())
                .isEqualTo(false);
        wireMock.verify(1, getRequestedFor(urlEqualTo("/missing-crest.png")));
    }
}
