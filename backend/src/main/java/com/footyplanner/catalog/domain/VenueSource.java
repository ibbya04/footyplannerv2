package com.footyplanner.catalog.domain;

public enum VenueSource {
    PHOTON("photon"),
    OVERRIDE("override");

    private final String dbValue;

    VenueSource(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static VenueSource fromDb(String value) {
        if (value == null) {
            return null;
        }
        for (VenueSource source : values()) {
            if (source.dbValue.equals(value)) {
                return source;
            }
        }
        throw new IllegalArgumentException("Unknown venue source: " + value);
    }
}
