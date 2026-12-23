package com.footyplanner.catalog.domain;

public record Competition(
        String slug,
        String name,
        String shortName,
        String groupKey,
        boolean featured,
        int sortOrder,
        int tbcWeeks,
        String tbcText,
        boolean tbcTv,
        boolean active,
        String espnLogoUrl,
        String crestKey,
        int crestAttempts) {}
