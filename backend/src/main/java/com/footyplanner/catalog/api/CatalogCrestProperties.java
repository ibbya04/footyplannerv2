package com.footyplanner.catalog.api;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "catalog.crests")
public record CatalogCrestProperties(String publicBaseUrl) {

    public CatalogCrestProperties {
        if (publicBaseUrl == null || publicBaseUrl.isBlank()) {
            publicBaseUrl = "http://localhost:9000/footyplanner-crests";
        }
    }
}
