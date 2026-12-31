package com.footyplanner.catalog.domain;

public record CatalogStatusSummary(
        long activeCompetitions,
        long fixtures,
        long venuesTotal,
        long venuesGeocoded,
        long teamsTotal,
        long teamsWithCrest) {}
