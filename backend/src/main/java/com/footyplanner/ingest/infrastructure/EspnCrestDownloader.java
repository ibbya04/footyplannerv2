package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.domain.CrestDownloadException;
import com.footyplanner.ingest.domain.CrestDownloader;
import com.footyplanner.ingest.domain.DownloadedCrest;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Downloads crest images over HTTP and validates MIME type and payload size (ADR 0009).
 */
@Component
class EspnCrestDownloader implements CrestDownloader {

    static final int MAX_BYTES = 2 * 1024 * 1024;

    private static final Map<String, String> ALLOWED_MIME_EXTENSIONS = Map.of(
            "image/png", "png",
            "image/webp", "webp",
            "image/jpeg", "jpg",
            "image/svg+xml", "svg");

    private final RestClient restClient;
    private final UpstreamResilience resilience;

    EspnCrestDownloader(@Qualifier("crestRestClient") RestClient restClient, UpstreamResilience resilience) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
        this.resilience = Objects.requireNonNull(resilience, "resilience must not be null");
    }

    @Override
    public DownloadedCrest download(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("url must not be blank");
        }

        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new CrestDownloadException("Invalid crest URL: " + url, false, e);
        }

        return resilience.execute(Upstream.CRESTS, () -> executeDownload(uri, url));
    }

    private DownloadedCrest executeDownload(URI uri, String url) {
        try {
            return restClient.get().uri(uri).exchange((request, response) -> {
                int status = response.getStatusCode().value();
                if (response.getStatusCode().isError()) {
                    boolean retryable = status == 429 || status >= 500;
                    throw new CrestDownloadException(
                            "Crest download failed with HTTP " + status + " for " + url, retryable);
                }

                String normalizedMime = normalizeMimeType(response.getHeaders().getContentType());
                String extension = normalizedMime == null ? null : ALLOWED_MIME_EXTENSIONS.get(normalizedMime);
                if (extension == null) {
                    throw new CrestDownloadException(
                            "Unsupported crest Content-Type '" + normalizedMime + "' for " + url, false);
                }

                long contentLength = response.getHeaders().getContentLength();
                if (contentLength > MAX_BYTES) {
                    throw new CrestDownloadException(
                            "Crest Content-Length (" + contentLength + ") exceeded max size of " + MAX_BYTES
                                    + " bytes for " + url,
                            false);
                }

                byte[] bytes = readBoundedBody(response.getBody());
                if (bytes.length == 0) {
                    throw new CrestDownloadException("Crest response body was empty for " + url, false);
                }
                if (bytes.length > MAX_BYTES) {
                    throw new CrestDownloadException(
                            "Crest response exceeded max size of " + MAX_BYTES + " bytes for " + url, false);
                }

                return new DownloadedCrest(bytes, normalizedMime, extension);
            });
        } catch (CrestDownloadException e) {
            throw e;
        } catch (ResourceAccessException | CancellationException e) {
            throw new CrestDownloadException("Crest download timed out / failed for " + url, true, e);
        } catch (RestClientException e) {
            throw new CrestDownloadException("Crest download failed for " + url, false, e);
        }
    }

    private static byte[] readBoundedBody(java.io.InputStream body) throws IOException {
        if (body == null) {
            return new byte[0];
        }
        return body.readNBytes(MAX_BYTES + 1);
    }

    private static String normalizeMimeType(MediaType mediaType) {
        if (mediaType == null) {
            return null;
        }
        return (mediaType.getType() + "/" + mediaType.getSubtype()).toLowerCase(Locale.ROOT);
    }
}
