package com.footyplanner.catalog.domain;

public final class FixtureNotFoundException extends RuntimeException {

    private final String fixtureId;

    public FixtureNotFoundException(String fixtureId) {
        super("Fixture not found: " + fixtureId);
        this.fixtureId = fixtureId;
    }

    public String fixtureId() {
        return fixtureId;
    }
}
