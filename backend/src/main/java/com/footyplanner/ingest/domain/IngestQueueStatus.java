package com.footyplanner.ingest.domain;

public enum IngestQueueStatus {
    OK("ok"),
    ERROR("error");

    private final String dbValue;

    IngestQueueStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static IngestQueueStatus fromDb(String value) {
        if (value == null) {
            return null;
        }
        for (IngestQueueStatus status : values()) {
            if (status.dbValue.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown ingest queue status: " + value);
    }
}
