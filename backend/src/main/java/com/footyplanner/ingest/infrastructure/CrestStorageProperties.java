package com.footyplanner.ingest.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ingest.crests.storage")
public record CrestStorageProperties(
        String endpoint,
        String region,
        String bucket,
        String accessKey,
        String secretKey,
        boolean pathStyleAccess,
        String cacheControl) {

    public CrestStorageProperties {
        if (region == null || region.isBlank()) {
            throw new IllegalArgumentException("ingest.crests.storage.region must not be blank");
        }
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalArgumentException("ingest.crests.storage.bucket must not be blank");
        }
        if (cacheControl == null || cacheControl.isBlank()) {
            cacheControl = "public, max-age=604800";
        }
    }
}
