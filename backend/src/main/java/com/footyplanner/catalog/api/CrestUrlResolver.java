package com.footyplanner.catalog.api;

import java.util.Objects;

public final class CrestUrlResolver {

    private final String normalizedBaseUrl;

    public CrestUrlResolver(String publicBaseUrl) {
        Objects.requireNonNull(publicBaseUrl, "publicBaseUrl must not be null");
        String trimmed = publicBaseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        this.normalizedBaseUrl = trimmed;
    }

    public String resolve(String crestKey, String espnLogoUrl) {
        if (crestKey != null && !crestKey.isBlank()) {
            String key = crestKey.trim();
            while (key.startsWith("/")) {
                key = key.substring(1);
            }
            return normalizedBaseUrl + "/" + key;
        }
        if (espnLogoUrl != null && !espnLogoUrl.isBlank()) {
            return espnLogoUrl.trim();
        }
        return null;
    }
}
