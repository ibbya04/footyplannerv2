package com.footyplanner.catalog.api;

import java.util.List;

public record CompetitionsResponse(List<CompetitionResponse> competitions) {
    public CompetitionsResponse {
        competitions = List.copyOf(competitions);
    }
}
