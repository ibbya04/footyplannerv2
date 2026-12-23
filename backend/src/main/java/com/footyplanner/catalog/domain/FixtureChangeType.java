package com.footyplanner.catalog.domain;

public enum FixtureChangeType {
    KICKOFF_MOVED("kickoff_moved"),
    TIME_CONFIRMED("time_confirmed"),
    VENUE_CHANGED("venue_changed"),
    STATUS_CHANGED("status_changed");

    private final String dbValue;

    FixtureChangeType(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }
}
