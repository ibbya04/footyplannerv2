package com.footyplanner.ingest.infrastructure;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ingest")
public record IngestHttpProperties(
        ClientProperties espn,
        ClientProperties photon,
        Duration connectTimeout,
        Duration readTimeout,
        String userAgent) {

    public IngestHttpProperties {
        Objects.requireNonNull(espn, "ingest.espn must not be null");
        Objects.requireNonNull(photon, "ingest.photon must not be null");
        if (connectTimeout == null) {
            connectTimeout = Duration.ofSeconds(5);
        }
        if (readTimeout == null) {
            readTimeout = Duration.ofSeconds(10);
        }
        if (userAgent == null || userAgent.isBlank()) {
            userAgent = "FootyPlanner/2.0";
        }
    }

    public record ClientProperties(String baseUrl) {
        public ClientProperties {
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new IllegalArgumentException("baseUrl must not be blank");
            }
        }
    }
}
