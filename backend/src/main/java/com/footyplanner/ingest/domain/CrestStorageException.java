package com.footyplanner.ingest.domain;

/**
 * Thrown when persisting a crest to object storage fails (network error, missing bucket,
 * auth failure, or S3 outage). Keeps AWS SDK exceptions confined to {@code infrastructure}.
 */
public class CrestStorageException extends RuntimeException {

    public CrestStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
