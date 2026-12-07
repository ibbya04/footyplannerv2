package com.footyplanner.catalog.domain;

public enum FixtureStatusState {
    PRE("pre"),
    IN("in"),
    POST("post");

    private final String dbValue;

    FixtureStatusState(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static FixtureStatusState fromDb(String value) {
        for (FixtureStatusState state : values()) {
            if (state.dbValue.equals(value)) {
                return state;
            }
        }
        throw new IllegalArgumentException("Unknown fixture status state: " + value);
    }
}
