# 0008. Decoupled enrichment jobs for venue geocoding and crest syncing

- **Status:** Accepted
- **Date:** 2026-12-23
- **Reversibility:** Easy (two-way door — plain application services whose trigger/schedule is wired in `1c`)

## Context

In FootyPlanner v1 on Cloudflare Workers, housekeeping was piggybacked onto the end of every 1-minute scoreboard run (geocoding 1 venue and copying a few crests per tick). That design existed because of Cloudflare Worker subrequest caps, tight wall-clock limits, and a single cron entrypoint.

In v2 on Java 21 / Spring Boot 3, those Worker limits are gone — **but upstream API limits still apply**:

- **Photon (Komoot OSM)** is a free, community-run public geocoder that will rate-limit (`429`) or block rapid, unbounded bursts.
- **ESPN's crest CDN** tolerates moderate batch downloads, but copying assets should still be bounded and isolated from live matchday traffic.
- **Live score refreshes** (`live_refresh`) must stay fast and isolated from Photon timeouts or object-storage hiccups.

Meanwhile, `catalog.venues` (`lat IS NULL`) and `catalog.teams` / `catalog.competitions` (`crest_key IS NULL`) already persist durable pending state in PostgreSQL.

## Decision

1. **Separate, decoupled enrichment services:** Keep `ScoreboardIngestionService` focused strictly on ESPN → Catalog syncing. Implement **venue geocoding** (`VenueGeocodingService`) and **crest copying** (`CrestSyncService`) as independent, bounded batch services in `ingest.application`.
2. **Database state as a durable work queue:** Each service queries `catalog` (via `ingest` outbound ports and `catalog.api`, per [ADR 0007](0007-cross-module-sync-boundary-and-ingestion-transactions.md)) for pending items ordered by `<attempts> ASC` up to configurable `batch-size` and `max-attempts` limits.
3. **Separate audit runs:** Expand `ingest.ingest_runs.run_type` (via Flyway `V4`) to record `'geocode'` and `'crest_sync'` runs alongside `'sweep'` and `'live_refresh'`.
4. **Item-level skip vs systemic abort:**
   - **Item-level misses/errors** (Photon returns no match; ESPN returns `404`, non-image MIME, or oversized payload) increment that item's `*_attempts` counter and continue the batch; the run finishes `ok`.
   - **Systemic/outage errors** (Photon `429`/`5xx`/timeout, or MinIO/S3 unreachable) abort the batch early without burning `*_attempts` on remaining items, record the run as `error` with counts completed so far, and rethrow.
5. **Override safety invariant:** Geocoding writes to `catalog.venues` only when `source IS NULL OR source <> 'override'` so Photon can never overwrite a manual `venue_override`.

## Alternatives considered

- **Keep piggybacking housekeeping at the end of scoreboard sweeps (v1-style with bigger batches):** Fewer scheduled loops and no `run_type` change, but couples sweep latency and failure domains to Photon/MinIO and delays enrichment when no sweeps are due.
- **In-process async events (`ApplicationEvent`) on entity discovery:** Instant enrichment with zero polling, but loses pending work on crash/restart unless backed by a durable broker or DB scan anyway.

## Consequences & Trade-offs

- **Faster, cleaner live refreshes & backlog draining:** Live score refreshes never wait on Photon/MinIO, and cold-start backlogs drain in bounded batches tuned to each upstream's rate limits (with Resilience4j policies added per-client in `1c`).
- **Two extra scheduled ticks to configure in `1c`:** Minor operational overhead, and a small `V4` migration to expand `ingest_runs.run_type` and add `catalog.competitions.crest_attempts`.
- **Polling overhead when idle:** Each tick runs a small indexed query that returns 0 rows in steady state — negligible at our scale.

## What would make us revisit this?

- In **Phase 4a**, once a message broker (Kafka/RabbitMQ) and Transactional Outbox are introduced, if we want event-driven `VenueDiscovered` / `TeamDiscovered` triggers instead of scheduled DB scans.
- If we ever run multiple `ingest` replicas concurrently, we would add row-level claiming (`FOR UPDATE SKIP LOCKED`) or distributed scheduler locking (e.g., ShedLock) so two replicas don't geocode the same venue simultaneously.
