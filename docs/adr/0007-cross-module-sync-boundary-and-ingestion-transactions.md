# 0007. Cross-module sync via outbound ports, coarse `api` facades, and module-owned transactions

- **Status:** Accepted
- **Date:** 2026-12-22
- **Reversibility:** Easy (in-process adapter & facade are thin; Phase 5 swaps only the `infrastructure` adapter)

## Context

In Slice `1b.2`, the `ingest` module must pass fetched ESPN scoreboard data into the `catalog` module to upsert teams, venues, and fixtures and record `fixture_changes`. Under [ADR 0003](0003-modular-monolith-boundaries-with-archunit.md) and [ADR 0005](0005-pragmatic-clean-module-architecture.md):

- Modules may only interact through another module's public `api` (never `domain`, `application`, or `infrastructure`).
- `application` layers cannot depend on `api` or `infrastructure`.
- Each module owns its own PostgreSQL schema (`ingest.*` vs `catalog.*`) so services can be extracted cleanly in Phase 5.

We need a repeatable pattern for synchronous cross-module calls and transaction boundaries before Phase 4 introduces asynchronous messaging.

## Decision

1. **Outbound port + in-process adapter (Anti-Corruption Layer):** `ingest.domain` defines a narrow outbound port (`CatalogSyncPort`) in `ingest`'s own language. `ingest.application` calls only that port. `ingest.infrastructure` implements it (`InProcessCatalogSyncAdapter`) by mapping to and calling `catalog.api.CatalogIngestionApi`.
2. **Coarse-grained batch contract with diffing inside `catalog`:** `CatalogIngestionApi` accepts a full scoreboard batch (`SyncScoreboardCommand`) and delegates to `catalog.application.CatalogIngestionService`, which owns venue-key derivation, fixture diffing (disruption statuses only), and upserts, returning summary counts.
3. **Module-owned transaction boundaries (never across HTTP or schemas):**
   - `ingest.application.ScoreboardIngestionService` is **not** `@Transactional`. It commits `ingest_runs` (`running`), performs the ESPN HTTP call with no open DB transaction, delegates to `CatalogSyncPort`, and commits `ingest_runs` (`ok` or `error`, rethrowing on error).
   - `catalog.application.CatalogIngestionService` owns a single `@Transactional` batch per scoreboard, upserting parents before children (`competitions` check → deduplicated `teams` & `venues` → `fixtures` → `fixture_changes`).

## Alternatives considered

- **Relax ArchUnit so `ingest.application` calls `catalog.api` directly:** Less mapping boilerplate today, but couples `ingest`'s orchestration and unit tests to `catalog`'s public DTOs and requires refactoring `ingest.application` during Phase 5 extraction.
- **Fine-grained per-entity calls (`upsertTeam`, `findFixture`, `upsertFixture`, `appendChange`) with diffing in `ingest`:** Chatty across a future network boundary, leaks `catalog` invariants into `ingest`, and splits one logical batch across many calls.
- **Single outer `@Transactional` spanning `ingest` and `catalog`:** Holds a HikariCP connection open during ESPN HTTP calls, couples two module schemas in one transaction, and rolls back `ingest_runs` error records on failure.

## Consequences & Trade-offs

- **Cleaner Phase 5 extraction:** Moving `ingest` or `catalog` out-of-process only swaps `InProcessCatalogSyncAdapter` and `CatalogIngestionApi` for HTTP/broker adapters — neither `application` layer changes.
- **Fast, isolated unit tests & safe pool usage:** `ingest.application` tests use an in-memory fake for `CatalogSyncPort`; no DB connection is ever held open during HTTP I/O.
- **Extra mapping boilerplate:** Data is translated across `ingest.domain` → `catalog.api` → `catalog.domain` records — an accepted trade-off for strict module decoupling.

## What would make us revisit this?

- In **Phase 4a**, when the Transactional Outbox and Kafka/RabbitMQ replace synchronous `ingest → catalog` calls with asynchronous `FixtureChanged` / `ScoreUpdated` events.
- If mapping overhead across simple read-only cross-module queries becomes disproportionate without providing real decoupling.
