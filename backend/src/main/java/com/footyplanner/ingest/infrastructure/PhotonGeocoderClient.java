package com.footyplanner.ingest.infrastructure;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.footyplanner.ingest.domain.GeoPoint;
import com.footyplanner.ingest.domain.GeocodePrecision;
import com.footyplanner.ingest.domain.GeocodeResult;
import com.footyplanner.ingest.domain.GeocoderClient;
import com.footyplanner.ingest.domain.UpstreamClientException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class PhotonGeocoderClient implements GeocoderClient {

    private final RestClient restClient;
    private final UpstreamResilience resilience;

    PhotonGeocoderClient(@Qualifier("photonRestClient") RestClient restClient, UpstreamResilience resilience) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
        this.resilience = Objects.requireNonNull(resilience, "resilience must not be null");
    }

    @Override
    public Optional<GeocodeResult> geocode(String venueName, String city, String country) {
        String stadiumQuery = joinNonBlank(venueName, city, country);
        if (!stadiumQuery.isBlank()) {
            Optional<GeoPoint> stadiumPoint = resilience.execute(Upstream.PHOTON, () -> query(stadiumQuery));
            if (stadiumPoint.isPresent()) {
                return Optional.of(new GeocodeResult(stadiumPoint.get(), GeocodePrecision.STADIUM));
            }
        }

        if (city != null && !city.isBlank()) {
            String cityQuery = joinNonBlank(city, country);
            if (!cityQuery.isBlank() && !cityQuery.equals(stadiumQuery)) {
                Optional<GeoPoint> cityPoint = resilience.execute(Upstream.PHOTON, () -> query(cityQuery));
                if (cityPoint.isPresent()) {
                    return Optional.of(new GeocodeResult(cityPoint.get(), GeocodePrecision.CITY));
                }
            }
        }

        return Optional.empty();
    }

    private Optional<GeoPoint> query(String q) {
        PhotonResponse response;
        try {
            response = restClient
                    .get()
                    .uri("/api?q={query}&limit=1", q)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        int status = res.getStatusCode().value();
                        boolean retryable = status == 429 || status >= 500;
                        throw new UpstreamClientException(
                                "Photon geocode request failed with HTTP " + status, retryable);
                    })
                    .body(PhotonResponse.class);
        } catch (UpstreamClientException e) {
            throw e;
        } catch (ResourceAccessException | CancellationException e) {
            throw new UpstreamClientException("Photon geocode request timed out / failed", true, e);
        } catch (RestClientException e) {
            throw new UpstreamClientException("Photon geocode response could not be parsed", false, e);
        }

        if (response == null
                || response.features() == null
                || response.features().isEmpty()) {
            return Optional.empty();
        }

        PhotonFeature first = response.features().getFirst();
        if (first == null || first.geometry() == null || first.geometry().coordinates() == null) {
            return Optional.empty();
        }

        List<Double> coords = first.geometry().coordinates();
        if (coords.size() < 2 || coords.get(0) == null || coords.get(1) == null) {
            return Optional.empty();
        }

        // GeoJSON coordinates are [longitude, latitude]
        double longitude = coords.get(0);
        double latitude = coords.get(1);
        return Optional.of(new GeoPoint(latitude, longitude));
    }

    private static String joinNonBlank(String... parts) {
        return Stream.of(parts)
                .filter(p -> p != null && !p.isBlank())
                .map(String::trim)
                .collect(Collectors.joining(", "));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PhotonResponse(List<PhotonFeature> features) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PhotonFeature(PhotonGeometry geometry) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PhotonGeometry(List<Double> coordinates) {}
}
