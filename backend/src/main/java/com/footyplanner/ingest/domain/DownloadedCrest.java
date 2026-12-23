package com.footyplanner.ingest.domain;

public record DownloadedCrest(byte[] content, String contentType, String extension) {

    public DownloadedCrest {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("content must not be null or empty");
        }
        if (contentType == null || contentType.isBlank()) {
            throw new IllegalArgumentException("contentType must not be blank");
        }
        if (extension == null || extension.isBlank()) {
            throw new IllegalArgumentException("extension must not be blank");
        }
    }
}
