package com.footyplanner.ingest.domain;

public enum IngestRunType {
    SWEEP("sweep"),
    LIVE_REFRESH("live_refresh"),
    GEOCODE("geocode"),
    CREST_SYNC("crest_sync");

    private final String dbValue;

    IngestRunType(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static IngestRunType fromDb(String value) {
        for (IngestRunType type : values()) {
            if (type.dbValue.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown ingest run type: " + value);
    }
}
