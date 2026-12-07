package com.footyplanner.catalog.domain;

import java.time.Instant;

public record Team(
        String espnId,
        String name,
        String shortName,
        String abbreviation,
        String espnLogoUrl,
        String crestKey,
        int crestAttempts,
        Instant updatedAt) {}
