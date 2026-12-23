package com.footyplanner.ingest.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.footyplanner.ingest.domain.CrestStorageException;
import java.net.URI;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

@Tag("integration")
@Testcontainers
class S3CrestStorageAdapterIntegrationTest {

    private static final String BUCKET = "footyplanner-crests";
    private static final String CACHE_CONTROL = "public, max-age=604800";

    @Container
    static final MinIOContainer MINIO =
            new MinIOContainer(DockerImageName.parse("pgsty/minio:latest").asCompatibleSubstituteFor("minio/minio"));

    private static S3Client s3Client;
    private static S3CrestStorageAdapter adapter;

    @BeforeAll
    static void setUpClientAndBucket() {
        s3Client = S3Client.builder()
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .endpointOverride(URI.create(MINIO.getS3URL()))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(MINIO.getUserName(), MINIO.getPassword())))
                .serviceConfiguration(
                        S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();

        s3Client.createBucket(CreateBucketRequest.builder().bucket(BUCKET).build());

        CrestStorageProperties properties = new CrestStorageProperties(
                MINIO.getS3URL(), "us-east-1", BUCKET, MINIO.getUserName(), MINIO.getPassword(), true, CACHE_CONTROL);
        adapter = new S3CrestStorageAdapter(s3Client, properties);
    }

    @AfterAll
    static void tearDownClient() {
        if (s3Client != null) {
            s3Client.close();
        }
    }

    @Test
    void putsObjectWithContentTypeAndCacheControlAndReadsItBack() {
        byte[] pngBytes = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

        adapter.put("teams/359.png", pngBytes, "image/png");

        ResponseBytes<GetObjectResponse> response = s3Client.getObjectAsBytes(
                GetObjectRequest.builder().bucket(BUCKET).key("teams/359.png").build());

        assertThat(response.asByteArray()).isEqualTo(pngBytes);
        assertThat(response.response().contentType()).isEqualTo("image/png");
        assertThat(response.response().cacheControl()).isEqualTo(CACHE_CONTROL);
    }

    @Test
    void overwritingSameKeyIsIdempotentAndReplacesBytes() {
        byte[] first = "first-version".getBytes();
        byte[] second = "second-version-updated".getBytes();

        adapter.put("competitions/eng.1.png", first, "image/png");
        adapter.put("competitions/eng.1.png", second, "image/webp");

        ResponseBytes<GetObjectResponse> response = s3Client.getObjectAsBytes(GetObjectRequest.builder()
                .bucket(BUCKET)
                .key("competitions/eng.1.png")
                .build());

        assertThat(response.asByteArray()).isEqualTo(second);
        assertThat(response.response().contentType()).isEqualTo("image/webp");
    }

    @Test
    void puttingToMissingBucketThrowsCrestStorageException() {
        CrestStorageProperties missingBucketProps = new CrestStorageProperties(
                MINIO.getS3URL(),
                "us-east-1",
                "nonexistent-bucket",
                MINIO.getUserName(),
                MINIO.getPassword(),
                true,
                CACHE_CONTROL);
        S3CrestStorageAdapter brokenAdapter = new S3CrestStorageAdapter(s3Client, missingBucketProps);

        assertThatThrownBy(() -> brokenAdapter.put("teams/999.png", new byte[] {1, 2, 3}, "image/png"))
                .isInstanceOf(CrestStorageException.class)
                .hasMessageContaining("teams/999.png")
                .hasMessageContaining("nonexistent-bucket");
    }

    @Test
    void rejectsInvalidInputsFailFast() {
        assertThatThrownBy(() -> adapter.put(null, new byte[] {1}, "image/png"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.put("  ", new byte[] {1}, "image/png"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.put("teams/1.png", null, "image/png"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.put("teams/1.png", new byte[0], "image/png"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adapter.put("teams/1.png", new byte[] {1}, " "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
