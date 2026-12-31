package com.footyplanner.catalog.api;

public record CatalogStatusDto(
        long activeCompetitions,
        long fixtures,
        long venuesTotal,
        long venuesGeocoded,
        long teamsTotal,
        long teamsWithCrest) {}
