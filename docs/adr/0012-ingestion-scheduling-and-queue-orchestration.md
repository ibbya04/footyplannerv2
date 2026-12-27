# 0012. Ingestion Scheduling and Queue Orchestration

- **Status:** Accepted
- **Date:** 2026-12-25
- **Reversibility:** Moderate (cadences, batch sizes, and backoff numbers are Easy via YAML config; switching away from single-instance `@Scheduled` to distributed locking or a standalone worker in Phase 4/5 is Moderate because triggers are isolated in `ingest.infrastructure`)

## Context

By the end of Slice 1c.1, the `ingest` module has three stateless application services (`ScoreboardIngestionService`, `VenueGeocodingService`, `CrestSyncService`), a durable `ingest.ingest_queue` table, and per-upstream Resilience4j policies that throw `UpstreamUnavailableException` when a circuit breaker is `OPEN` or a rate limiter times out (ADR 0011).

None of these services run automatically yet. We need an orchestration and scheduling layer that:

1. Keeps fixtures fresh across all ~26 active European competitions over a rolling multi-month horizon without hammering ESPN.
2. Polls live matchday scores frequently without wasting requests on leagues with no active matches.
3. Runs decoupled venue geocoding and crest syncing (ADR 0008) independently so slow Photon/MinIO work never blocks live refreshes.
4. Respects Resilience4j's `UpstreamUnavailableException` so an upstream outage pauses a tick cleanly instead of poisoning `consecutive_errors` or `*_attempts` counters.
5. Stays strictly decoupled from `catalog` internals (ADRs 0003, 0007, 0010) and stays disabled during automated tests.

## Decision

1. **In-process Spring `@Scheduled(fixedDelay)` with a dedicated 4-thread `TaskScheduler`:**
   - Enable scheduling via a dedicated `@Configuration` class guarded by `@ConditionalOnProperty(name = "ingest.scheduling.enabled", havingValue = "true", matchIfMissing = true)` so `@SpringBootTest` suites disable background ticks cleanly (`ingest.scheduling.enabled: false`).
   - Configure `spring.task.scheduling.pool.size: 4` (with graceful shutdown `await-termination: true`) so each of the 4 independent loops (`sweep`, `live_refresh`, `geocode`, `crest_sync`) has its own thread and a slow Photon/MinIO batch can never starve `live_refresh`.
   - Use `fixedDelay` (not `fixedRate` or `cron`) so no loop can overlap with itself inside a single JVM and slow ticks naturally apply backpressure.
   - Keep `@Scheduled` methods as thin triggers in `ingest.infrastructure` (`IngestScheduler`) that delegate to plain, `Clock`-injectable orchestrator services in `ingest.application` for deterministic unit testing.
   - Rely on bounded batch sizes and finite I/O timeouts (`RestClient` connect/read timeouts, Resilience4j limits, AWS SDK timeouts, HikariCP timeouts) to prevent stuck runs.

2. **Durable sweep queue (`ingest.ingest_queue`) seeding, tiered cadence, and backoff:**
   - Discover active competitions via a read method on `catalog.api` (`findActiveCompetitionSlugs()`), wrapped by an outbound port/adapter in `ingest` (per ADR 0007 / ADR 0010).
   - Maintain a rolling horizon of **current month + 2 months** (3 months total, configurable via `months-ahead: 2`): ensure `(competition_slug, year_month)` rows exist via idempotent `INSERT ... ON CONFLICT DO NOTHING` and prune rows older than `currentMonth`.
   - Drain up to `batch-size: 5` due items (`next_due_at <= now ORDER BY next_due_at ASC`) per `1m` tick.
   - On `OK` fetch: reset `consecutive_errors = 0`, clear `last_error`, and schedule `next_due_at` using tiered proximity intervals:
     - Current month (`+0`): **3 hours**
     - Next month (`+1`): **12 hours**
     - Future months (`+2+`): **24 hours**
   - On non-circuit failure (`4xx`, parse error, retries exhausted while breaker stays closed, or DB error): increment `consecutive_errors`, record `last_status = 'error'` and `last_error`, push `next_due_at` forward with exponential backoff (`15m → 30m → 1h → 2h → 4h → 6h` cap), and continue processing remaining items in the tick.

3. **Targeted live matchday refresh (`live_refresh`):**
   - Query `catalog.api` (`findLiveCompetitionSlugs(Instant asOf)`) every `1m` for distinct active competitions with at least one fixture where `status_state = 'in'` OR (`status_state = 'pre'` AND `kickoff_at BETWEEN now - 3h AND now + 15m`), bounded by `kickoff_at >= now - 12h` for index efficiency.
   - Fetch a 2-day UTC window (`todayUtc.minusDays(1)..todayUtc`) per live competition so late-evening European matches crossing UTC midnight never strand in `in` state.
   - Isolate non-circuit errors per competition (log and continue refreshing the remaining live leagues).

4. **Independent enrichment loops (`geocode` & `crest_sync`):**
   - Run `VenueGeocodingService` (`fixedDelay: 2m`, `batch-size: 10`, `max-attempts: 5`) and `CrestSyncService` (`fixedDelay: 2m`, `batch-size: 20`, `max-attempts: 5`) on their own scheduled threads.

5. **`UpstreamUnavailableException` short-circuiting policy:**
   - When `UpstreamUnavailableException` is thrown (circuit `OPEN` or rate-limit timeout):
     - **`sweep`:** Abort the rest of the tick immediately and **leave the affected item's queue row untouched** (do not increment `consecutive_errors` or overwrite `last_status`/`next_due_at`). Because `fixedDelay` (`1m`) exceeds ESPN's `30s` open-circuit cooldown, the next tick naturally retries once the breaker transitions to `HALF_OPEN`.
     - **`live_refresh`:** Log a `WARN` and abort the rest of the tick immediately.
     - **`geocode` & `crest_sync`:** The services already abort the batch without burning `*_attempts` and record partial counts on `ingest_runs` (ADR 0008); the scheduler catches `UpstreamUnavailableException` and logs a concise `WARN` without noisy stack traces.

## Alternatives considered

- **External OS/Docker cron triggering internal HTTP endpoints (v1 Cloudflare Cron pattern):** Rejected because it requires building and securing internal admin endpoints before Phase 3 Auth and splits scheduling configuration outside the Spring Boot app.
- **Dedicated DB job engine (Quartz / JobRunr):** Rejected as unnecessary operational and schema overhead for 4 fixed internal loops when durable queue/pending state already lives cleanly in PostgreSQL.
- **Spring `@Scheduled(fixedRate)` or `cron` expressions:** Rejected for queue-draining loops because `fixedRate` risks back-to-back pile-ups when an upstream is slow, and `cron` adds unnecessary wall-clock coupling.
- **Deferring `next_due_at` on `UpstreamUnavailableException` (e.g., `+2m`):** Rejected because when the entire upstream is unavailable, letting other items jump ahead provides no benefit and adds an unnecessary DB write; leaving the row untouched lets the `fixedDelay` interval pace the retry naturally.
- **Per-tick wall-clock time budget inside batch loops:** Deferred for now to keep Slice 1c.2 focused; bounded batch sizes and I/O timeouts already cap worst-case tick duration.

## Consequences & Trade-offs

- **Easier:** Zero new runtime dependencies or tables, clean thread isolation between live refreshes and slow enrichment jobs, deterministic unit testing via injected `Clock`, and zero background interference in tests.
- **Harder / Trade-offs:**
  - Single-instance assumption: running two backend replicas simultaneously without coordination would cause both instances to run the same due sweep/enrichment items concurrently.
  - A genuinely hung I/O call (e.g., an unbounded PostgreSQL lock with `statement_timeout = 0`) would stall that specific loop's `fixedDelay` until the call returns or the JVM restarts; we mitigate this with strict I/O timeouts and Phase 2 staleness alerting on `ingest_runs`.
  - Seeding `ingest_queue` via `ON CONFLICT DO NOTHING` at the start of each sweep tick runs a tiny (~78-row) index check on every tick; negligible at our scale, though trivially memoizable by `YearMonth` if needed later.

## What would make us revisit this?

- Running multiple replicas of the monolith or extracting the Ingestion Service in **Phase 5c**, which will require distributed scheduler locking (e.g., `ShedLock`) or row-level claiming (`SELECT ... FOR UPDATE SKIP LOCKED`) so replicas do not duplicate work.
- Observing slow-drip ticks taking too long in **Phase 2a/2b** observability dashboards, which would justify adding a per-tick wall-clock budget and/or PostgreSQL `statement_timeout`.
- Migrating enrichment triggers to event-driven consumers (`VenueDiscovered` / `TeamDiscovered`) once a message broker is introduced in **Phase 4a**.
