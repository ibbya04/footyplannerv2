package com.footyplanner.catalog.domain;

public enum VenuePrecision {
    STADIUM("stadium"),
    CITY("city");

    private final String dbValue;

    VenuePrecision(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static VenuePrecision fromDb(String value) {
        if (value == null) {
            return null;
        }
        for (VenuePrecision precision : values()) {
            if (precision.dbValue.equals(value)) {
                return precision;
            }
        }
        throw new IllegalArgumentException("Unknown venue precision: " + value);
    }
}
