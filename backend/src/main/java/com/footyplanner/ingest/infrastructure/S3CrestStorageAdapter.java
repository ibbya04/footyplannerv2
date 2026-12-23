package com.footyplanner.ingest.infrastructure;

import com.footyplanner.ingest.domain.CrestStorageException;
import com.footyplanner.ingest.domain.CrestStoragePort;
import java.util.Objects;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/**
 * AWS SDK v2 implementation of {@link CrestStoragePort}, talking to local MinIO or
 * any S3-compatible object store (ADR 0009).
 */
@Component
class S3CrestStorageAdapter implements CrestStoragePort {

    private final S3Client s3Client;
    private final String bucket;
    private final String cacheControl;

    S3CrestStorageAdapter(S3Client s3Client, CrestStorageProperties properties) {
        this.s3Client = Objects.requireNonNull(s3Client, "s3Client must not be null");
        Objects.requireNonNull(properties, "properties must not be null");
        this.bucket = properties.bucket();
        this.cacheControl = properties.cacheControl();
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("content must not be null or empty");
        }
        if (contentType == null || contentType.isBlank()) {
            throw new IllegalArgumentException("contentType must not be blank");
        }

        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType)
                .cacheControl(cacheControl)
                .build();

        try {
            s3Client.putObject(request, RequestBody.fromBytes(content));
        } catch (SdkException e) {
            throw new CrestStorageException("Failed to upload crest '" + key + "' to bucket '" + bucket + "'", e);
        }
    }
}
