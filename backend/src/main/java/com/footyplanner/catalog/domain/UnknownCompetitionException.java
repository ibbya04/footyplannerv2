package com.footyplanner.catalog.domain;

/**
 * Thrown when ingestion attempts to sync fixtures for a competition slug that
 * does not exist in {@code catalog.competitions}.
 */
public class UnknownCompetitionException extends RuntimeException {

    private final String competitionSlug;

    public UnknownCompetitionException(String competitionSlug) {
        super("Unknown competition slug: " + competitionSlug);
        this.competitionSlug = competitionSlug;
    }

    public String competitionSlug() {
        return competitionSlug;
    }
}
