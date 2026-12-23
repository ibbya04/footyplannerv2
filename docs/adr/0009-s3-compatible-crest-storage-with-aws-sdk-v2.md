# 0009. S3-compatible crest storage with MinIO and AWS SDK for Java v2

- **Status:** Accepted
- **Date:** 2026-12-23
- **Reversibility:** Moderate (SDK swap is Easy behind `CrestStoragePort`; persisted `crest_key` format is Moderate once populated)

## Context

FootyPlanner self-hosts team and competition crests rather than hotlinking ESPN's CDN directly. We need:

- Local object storage in `docker-compose.yml` and Testcontainers for offline development and testing.
- A Java S3 client library for uploading crests from `ingest`.
- A durable `crest_key` naming and validation contract persisted in `catalog.teams` and `catalog.competitions`.

## Decision

1. **MinIO locally, S3-compatible API everywhere:** Add `minio/minio` (S3 API on `:9000`, console on `:9001`) plus a one-shot `minio/mc` init container to `docker-compose.yml` to provision the `footyplanner-crests` bucket at startup.
2. **AWS SDK for Java v2 (`software.amazon.awssdk:s3` + `url-connection-client`):** Chosen primarily because it is the industry-standard Java S3 client and provides direct hands-on learning value with S3 buckets, credentials, metadata, and the S3 API. Configured with `endpointOverride` and `forcePathStyle(true)` for local MinIO, and isolated behind a narrow `ingest.domain.CrestStoragePort` interface (`put(key, bytes, contentType)`).
3. **Deterministic relative `crest_key` layout:**
   - Teams: `teams/{espnId}.{ext}`
   - Competitions: `competitions/{slug}.{ext}`
   - Storing only the relative key (not a full URL) decouples `catalog` from the bucket hostname or CDN, leaving `1d` free to serve crests via a public bucket/CDN URL or a backend proxy.
4. **Download validation & object metadata:** Before uploading, validate an explicit image MIME allowlist (`image/png`, `image/webp`, `image/jpeg`, `image/svg+xml` → canonical extension), reject empty (`0` bytes) and oversized (`> 2 MiB`) payloads, and set `Content-Type` and `Cache-Control: public, max-age=604800` on `PutObject`.

## Alternatives considered

- **MinIO Java SDK (`io.minio:minio`):** Slightly shorter setup for MinIO, but pulls heavier transitive dependencies (OkHttp, Guava, BouncyCastle, SimpleXML), is less standard across Java/Spring production stacks, and offers less transferable S3 API experience.
- **PostgreSQL `BYTEA` column:** Avoids running MinIO, but bloats DB storage/WAL/backups and holds HikariCP connections open while streaming binary assets.
- **Local container filesystem:** Breaks as soon as we run multiple backend replicas (Phase 4d) or extract `ingest` into its own service (Phase 5c).
- **Content-hashed keys (`teams/{espnId}-{sha256}.{ext}`):** Enables immutable CDN URLs, but adds orphan cleanup complexity for ~1,000 tiny crests that rarely change.

## Consequences & Trade-offs

- **Zero-code cloud portability:** Moving from local MinIO to AWS S3 or Cloudflare R2 in production requires only configuration changes (`endpoint`, `region`, credentials, `path-style`).
- **Lightweight runtime footprint:** `url-connection-client` avoids pulling Netty/Apache HTTP client dependencies and works cleanly with Java 21 virtual threads.
- **S3 path-style gotcha:** Must keep `forcePathStyle(true)` configurable so local MinIO works while virtual-hosted-style AWS S3 remains supported in production.
- **Minor orphan risk on format change:** If a team's crest changes format (e.g., `.png` → `.svg`) on a future refresh, the old object remains in the bucket unless explicitly cleaned up.

## What would make us revisit this?

- If crests need instant cache invalidation on frequent updates, we can switch to content-hashed keys or add a CDN purge step.
- If we later serve private/user-uploaded assets (e.g., passport photos), we would extend `CrestStoragePort` (or add a dedicated storage port) with presigned URL generation.
