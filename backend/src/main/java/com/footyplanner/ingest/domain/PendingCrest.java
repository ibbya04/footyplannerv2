package com.footyplanner.ingest.domain;

import java.util.Objects;

public record PendingCrest(CrestTargetType targetType, String entityId, String espnLogoUrl) {

    public PendingCrest {
        Objects.requireNonNull(targetType, "targetType must not be null");
        if (entityId == null || entityId.isBlank()) {
            throw new IllegalArgumentException("entityId must not be blank");
        }
        if (espnLogoUrl == null || espnLogoUrl.isBlank()) {
            throw new IllegalArgumentException("espnLogoUrl must not be blank");
        }
    }

    public String storageKey(String extension) {
        if (extension == null || extension.isBlank()) {
            throw new IllegalArgumentException("extension must not be blank");
        }
        String prefix =
                switch (targetType) {
                    case COMPETITION -> "competitions";
                    case TEAM -> "teams";
                };
        return prefix + "/" + entityId + "." + extension;
    }
}
