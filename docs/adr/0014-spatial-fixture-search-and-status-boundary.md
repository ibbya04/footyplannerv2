# 0014. Spatial Fixture Search and Status Endpoint Boundary

- **Status:** Accepted
- **Date:** 2026-12-31
- **Reversibility:** Moderate (PostGIS SQL details and additive status fields are Easy two-way doors; spatial HTTP query params and cross-module `/api/v1/status` ownership become Moderate once the frontend OpenAPI client in Chunk 1e depends on them)

## Context

In Slice 1d.1 ([ADR 0013](0013-catalog-read-api-contract-and-projections.md)), we exposed `GET /api/v1/competitions`, `GET /api/v1/fixtures`, and `GET /api/v1/fixtures/{id}` with date-range, competition, status, text search, sorting, and offset pagination. Two capabilities remain to complete the core read API before OpenAPI generation (Slice 1d.3):

1. **Server-side spatial search on `GET /api/v1/fixtures`:** Visitors need to search fixtures within a radius of a Place ("Near a place") and within the visible map viewport using our PostGIS `catalog.venues.location` (`geography(Point, 4326)`) column and `GiST` index (`idx_venues_location`).
2. **System & ingestion freshness endpoint (`GET /api/v1/status`):** The UI needs the latest completed ingest run timestamp (`DataUpdated.tsx`), and developers/operators need queue backlog and catalog completeness counts. However, [ArchitectureTest.java](../../backend/src/test/java/com/footyplanner/ArchitectureTest.java) enforces acyclic module dependencies (`modulesShouldBeFreeOfCycles`), and `ingest` already depends on `catalog.api`—so `catalog` cannot call `ingest.api`.

## Decision

1. **Spatial query parameter contract on `GET /api/v1/fixtures`:**
   - **Radius search:** Accept `lat`, `lng`, and `radiusKm` as a strict all-or-nothing group. Validate `lat ∈ [-90, 90]`, `lng ∈ [-180, 180]`, `0 < radiusKm <= 500`, and finite numeric values (rejecting `NaN`/`Infinity` or partial groups with RFC 7807 `400` `urn:footyplanner:problem:invalid-query`).
   - **Viewport search:** Accept four explicit parameters (`minLat`, `minLng`, `maxLat`, `maxLng`) as a strict all-or-nothing group matching `BoundingBox` (`-90 <= minLat <= maxLat <= 90`, `-180 <= minLng <= maxLng <= 180`, finite values). Explicit names avoid `lng,lat` ordering mistakes common with comma-separated `bbox` strings and generate clean OpenAPI parameters.
   - **Combinable filters:** Radius and viewport filters may be supplied together and are combined with `AND` alongside all existing `1d.1` filters (`from`, `to`, `competition`, `status`, `q`).
2. **PostGIS SQL predicates, `distanceKm`, and `sort=distance_asc`:**
   - Execute radius and viewport filtering directly inside `JdbcFixtureQueryRepository` in a single joined query (and matching `SELECT COUNT(*)` joining `catalog.venues v`) rather than pre-fetching `List<Venue>` from `VenueRepository`.
   - Use `v.location IS NOT NULL AND ST_DWithin(v.location, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography, :radiusMeters)` for radius search and `v.location IS NOT NULL AND ST_Intersects(v.location, ST_MakeEnvelope(:minLng, :minLat, :maxLng, :maxLat, 4326)::geography)` for viewport search, keeping `v.location` as `geography` so Postgres can use `idx_venues_location` (`GiST`).
   - Exclude fixtures with un-geocoded or null venues (`v.location IS NULL`) whenever a spatial filter is active, while keeping `LEFT JOIN catalog.venues` for non-spatial queries.
   - Compute `distanceKm` via `ST_Distance(v.location, ...) / 1000.0` when radius search is active, rounded to 1 decimal place in `FixtureView` / `FixtureResponse`, and `null` otherwise (including viewport-only queries and `GET /api/v1/fixtures/{id}`).
   - Add `FixtureSort.DISTANCE_ASC` (`distance_asc`), valid only when radius parameters are present (otherwise `400 invalid-query`), ordering by exact unrounded `distance_meters ASC, f.kickoff_at ASC, f.espn_id ASC` for deterministic pagination across fixtures at the same venue.
3. **`GET /api/v1/status` module ownership ("A-Lite" controller-edge composition):**
   - Place `IngestStatusController` in `ingest.api` serving `GET /api/v1/status`.
   - Compose `IngestStatusService` (`ingest.application`, reading `ingest.ingest_runs` and `ingest.ingest_queue`) and a narrow read-only `CatalogStatusApi` (`catalog.api`, implemented by `CatalogQueryService` reading aggregate counts from `catalog.*`) directly inside `IngestStatusController`.
   - This preserves the existing one-way `ingest → catalog.api` dependency (zero module cycles), keeps `ingest.domain` and `ingest.application` completely free of `catalog` imports, and avoids introducing pass-through port/adapter classes solely to relay six read-only integer counts.
4. **Status payload shape & `lastRun` semantics:**
   - Return `{ lastRun, queue, catalog }`:
     - `lastRun`: Most recent **finished** run (`WHERE finished_at IS NOT NULL ORDER BY finished_at DESC, id DESC LIMIT 1`, or `null` if none has finished yet) so UI freshness indicators do not flicker blank while a new sweep is mid-flight. Includes `runType`, `status`, `startedAt`, `finishedAt`, `fixturesUpserted`, `changesDetected`, `venuesGeocoded`, `crestsCopied`, and nullable `errorMessage` for local dev/operational diagnostics.
     - `queue`: `{ total, due, errored, neverFetched }` from `ingest.ingest_queue`.
     - `catalog`: `{ activeCompetitions, fixtures, venuesTotal, venuesGeocoded, teamsTotal, teamsWithCrest }` from `catalog.*`.

## Alternatives considered

- **Single `bbox=minLng,minLat,maxLng,maxLat` CSV parameter:** Shorter URLs and aligns with OGC/GeoJSON, but invites silent `lat`/`lng` swap bugs and requires manual string parsing instead of Spring `Double` binding.
- **Mutually exclusive radius and viewport filters:** Slightly simpler validation, but prevents a map UI from combining "Near a place" with viewport clipping while panning/zooming.
- **Full port/adapter indirection (`CatalogStatusPort` + `CatalogStatusAdapter`) inside `ingest`:** Strictly mirrors `1b.2`/`1b.3` write boundaries ([ADR 0007](0007-cross-module-sync-boundary-and-ingestion-transactions.md), [ADR 0010](0010-cross-module-port-and-adapter-naming-convention.md)), but adds three pass-through classes with no business logic for a purely read-only HTTP status projection.
- **Ingest-only `/api/v1/status` or a 6th top-level `status` module:** Ingest-only omits useful catalog completeness visibility; a 6th top-level package adds structural ceremony outside our five planned modules.
- **Omitting `errorMessage` from `lastRun`:** Safer for unauthenticated public internet traffic, but slows down local debugging during Phases 1–2; accepted as a conscious trade-off to revisit before public deployment.

## Consequences & Trade-offs

- **Single-query spatial search with accurate pagination:** Filtering, distance calculation, sorting, and pagination happen in Postgres using the `GiST` index with no N+1 queries or `IN (...)` venue key lists.
- **Clean ArchUnit compliance with minimal boilerplate:** `catalog` stays completely unaware of `ingest`, and `ingest.application`/`ingest.domain` stay unaware of `catalog.api`.
- **Accepted trade-offs:**
  - `minLng <= maxLng` does not wrap across the ±180° antimeridian (fine for European football).
  - Exposing raw `errorMessage` on `/api/v1/status` is convenient for local development and testing, but could leak upstream error strings if exposed unauthenticated on the public internet.
  - When `ingest` is extracted as a separate service in Phase 5c, `/api/v1/status` will either drop `catalog` counts, split into two endpoints behind the API Gateway, or call `catalog` over HTTP/events.

## What would make us revisit this?

- **Public production exposure (Phase 3 / Phase 5e):** Before exposing `/api/v1/status` publicly without auth, strip or sanitize `lastRun.errorMessage` (or gate diagnostic details behind an admin role).
- **Phase 2 load testing (`EXPLAIN ANALYZE`):** If combined date + spatial queries choose suboptimal join orders under matchday load, tune composite indexes or evaluate `ST_DWithin` selectivity.
- **Global expansion:** If non-European fixtures near the ±180° antimeridian are added, support split bounding boxes when `minLng > maxLng`.
- **Phase 5c microservice extraction:** Split `ingest` and `catalog` status aggregation at the API Gateway or via async events so `ingest` does not make a synchronous HTTP call to `catalog` just for status counts.
