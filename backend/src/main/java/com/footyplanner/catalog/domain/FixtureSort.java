package com.footyplanner.catalog.domain;

import java.util.Locale;

public enum FixtureSort {
    KICKOFF_ASC("kickoff_asc"),
    KICKOFF_DESC("kickoff_desc"),
    DISTANCE_ASC("distance_asc");

    private final String paramValue;

    FixtureSort(String paramValue) {
        this.paramValue = paramValue;
    }

    public String paramValue() {
        return paramValue;
    }

    public static FixtureSort fromParam(String raw) {
        if (raw == null || raw.isBlank()) {
            return KICKOFF_ASC;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (FixtureSort value : values()) {
            if (value.paramValue.equals(normalized)) {
                return value;
            }
        }
        throw new IllegalArgumentException(
                "Invalid sort '" + raw + "'; expected one of: kickoff_asc, kickoff_desc, distance_asc");
    }
}
