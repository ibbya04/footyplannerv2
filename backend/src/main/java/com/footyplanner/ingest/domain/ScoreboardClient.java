package com.footyplanner.ingest.domain;

import java.time.LocalDate;

public interface ScoreboardClient {
    FetchedScoreboard fetchScoreboard(String competitionSlug, LocalDate from, LocalDate to);
}
