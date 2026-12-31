# 0013. Catalog Read API Contract, Projections, and Error Handling

- **Status:** Accepted
- **Date:** 2026-12-30
- **Reversibility:** Moderate (read projections and crest URL formatting are Easy two-way doors; HTTP pagination/query contracts become Moderate–Expensive once external or frontend clients rely on them)

## Context

In Phases 1a–1c, we built the `catalog` schema, PostGIS spatial model, `JdbcClient` write repositories, and resilient ingestion/enrichment pipelines. We now need to expose public read endpoints under `/api/v1` (`GET /api/v1/competitions`, `GET /api/v1/fixtures`, and `GET /api/v1/fixtures/{id}`) that:

- Move date filtering, competition/status filtering, text search, sorting, and pagination into PostgreSQL instead of shipping 62 days of fixtures to the browser.
- Avoid N+1 queries when returning enriched fixtures (nested home/away teams and venue details) while staying true to Pragmatic Clean module boundaries ([ADR 0005](0005-pragmatic-clean-module-architecture.md)) and `JdbcClient` persistence ([ADR 0006](0006-spring-jdbc-client-for-persistence.md)).
- Return consistent, machine-readable HTTP errors and resolve self-hosted crest URLs without coupling `catalog` to `ingest`'s S3 write configuration ([ADR 0009](0009-s3-compatible-crest-storage-with-aws-sdk-v2.md)).

## Decision

1. **Offset pagination & half-open `LocalDate` bounds on `GET /api/v1/fixtures`:**
   - Use 0-based `page` (default `0`) and `size` (default `50`, max `200`) returning `{ items, page, size, totalElements, totalPages }`.
   - Always include a deterministic tie-breaker (`ORDER BY f.kickoff_at ASC|DESC, f.espn_id ASC`) so simultaneous kick-offs have stable page boundaries.
   - Accept `from` and `to` as ISO `LocalDate` (`YYYY-MM-DD`, default `today` → `today + 14 days`, max span `90 days`, rejecting `from > to`). Translate them to index-friendly half-open UTC `TIMESTAMPTZ` predicates (`f.kickoff_at >= :fromStart AND f.kickoff_at < :toExclusiveEnd`) rather than `BETWEEN` or `DATE(kickoff_at)` so B-tree indexes (`idx_fixtures_kickoff_at`) remain usable and no sub-second/late-night kick-offs are dropped.
2. **Dedicated read-model projections + two-query `COUNT(*)`:**
   - Introduce a read-side port (`FixtureQueryRepository`) in `catalog.domain` returning immutable `FixtureView` projections (joined across `fixtures`, home/away `teams`, and `LEFT JOIN venues`) rather than hydrating separate write-side repositories.
   - Compute `totalElements` via a dedicated `SELECT COUNT(*)` sharing the same parameterized `WHERE` builder as the `LIMIT/OFFSET` query, ensuring accurate totals even when a caller requests a page past the end of the result set.
3. **RFC 7807 `ProblemDetail` errors & domain query validation:**
   - Enable `spring.mvc.problemdetails.enabled: true` and add a module-scoped `CatalogExceptionHandler` (`@RestControllerAdvice` scoped to `catalog.api`) returning `application/problem+json` with stable `urn:footyplanner:problem:*` types (`invalid-query` → `400`, `fixture-not-found` → `404`).
   - Validate query invariants (`from <= to`, span `<= 90d`, `page >= 0`, `1 <= size <= 200`, valid status/sort) in a pure-Java `FixtureSearchCriteria` value object in `catalog.domain` rather than adding Bean Validation dependencies.
4. **Direct public crest URLs & raw `groupKey`:**
   - Configure a `catalog`-owned property `catalog.crests.public-base-url` (defaulting to `${CRESTS_PUBLIC_BASE_URL:http://localhost:9000/footyplanner-crests}`) so `catalog` never imports `ingest.infrastructure` config and write endpoints stay decoupled from public browser/CDN URLs.
   - Resolve crest URLs in order: `<publicBaseUrl>/<crestKey>` when `crest_key` is present, falling back to `espn_logo_url` while async crest sync is pending, else `null`.
   - Return `groupKey` directly from `GET /api/v1/competitions` and keep UI group labels/colors in the frontend.

## Alternatives considered

- **Keyset / cursor pagination (`cursor` + `limit`):** Better deep-page performance (`O(log N + limit)`) and immune to row drift during live sweeps, but adds opaque cursor encoding across multiple sort modes (including `distance_asc` in Slice 1d.2) and prevents showing `totalElements`/`totalPages`. Offset pagination is simpler and sufficient for bounded 90-day European fixture windows.
- **`Instant` query parameters for `from`/`to`:** Eliminates UTC-vs-local-day ambiguity for non-European timezones, but makes URLs more verbose than `YYYY-MM-DD` for a European football calendar where UTC days align with local matchdays.
- **Single query with `COUNT(*) OVER()`:** Saves one DB round-trip, but returns zero rows (and therefore loses the real `totalElements`) when `page` is past the last page, and forces Postgres to materialize the full window before slicing.
- **Proxying crests through Spring Boot (`GET /api/v1/crests/{key}`):** Keeps the object bucket private, but adds S3 client/credential coupling to `catalog` and turns the API server into an image proxy.

## Consequences & Trade-offs

- **Simple, predictable API for Chunk 1e:** Offset pagination, `LocalDate` filters, and RFC 7807 errors map cleanly to OpenAPI 3 and React Query.
- **Zero N+1 & clean ArchUnit boundaries:** Joined `FixtureView` projections keep SQL fast in one query per page while keeping `catalog.domain` framework-free and decoupled from `ingest`.
- **Accepted trade-offs:**
  - Offset pagination can shift rows if a sweep inserts/moves a fixture between page requests, and deep offsets scan discarded rows (mitigated by the 90-day cap and small result sets).
  - Direct public crest URLs require public anonymous `GET` on the crest bucket (fine for public club crests), keep the local bucket name/port in sync across `ingest` and `catalog` config, and temporarily hit `espncdn.com` until the async crest-sync job populates `crest_key`.

## What would make us revisit this?

- **Pagination:** If Phase 2 load tests (`k6` + `EXPLAIN ANALYZE`) show deep `OFFSET` scans or `COUNT(*)` queries becoming a p99 bottleneck, or if live matchday ingestion drift causes visible duplicate/missing fixtures in infinite scroll → add cursor pagination alongside or replacing offset.
- **Crest fallback / CSP:** If strict Content-Security-Policy rules or ESPN CDN blocking make `espn_logo_url` fallbacks undesirable → return `null` until `crest_key` is populated (one-line change in the crest URL resolver).
- **Timezones:** If non-European usage makes local-day boundary filtering important → add an optional `tz` parameter or `Instant` filter overload.
