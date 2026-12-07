package com.footyplanner.ingest.domain;

public enum IngestRunStatus {
    RUNNING("running"),
    OK("ok"),
    ERROR("error");

    private final String dbValue;

    IngestRunStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static IngestRunStatus fromDb(String value) {
        for (IngestRunStatus status : values()) {
            if (status.dbValue.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown ingest run status: " + value);
    }
}
