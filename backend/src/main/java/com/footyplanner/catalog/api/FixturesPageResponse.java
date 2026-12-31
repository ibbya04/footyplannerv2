package com.footyplanner.catalog.api;

import java.time.LocalDate;
import java.util.List;

public record FixturesPageResponse(
        LocalDate from,
        LocalDate to,
        List<FixtureResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public FixturesPageResponse {
        items = List.copyOf(items);
    }
}
