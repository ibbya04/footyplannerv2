package com.footyplanner.ingest.domain;

/**
 * Outbound port for persisting team and competition crest binaries in S3-compatible
 * object storage (ADR 0009).
 */
public interface CrestStoragePort {

    void put(String key, byte[] content, String contentType);
}
