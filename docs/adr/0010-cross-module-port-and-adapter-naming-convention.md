# 0010. Consistent naming convention for cross-module ports and adapters

- **Status:** Accepted
- **Date:** 2026-12-23
- **Reversibility:** Easy (two-way door — pure internal rename with no schema or wire-contract impact)

## Context

After introducing a second `ingest → catalog` flow (venue geocoding in `1b.3` alongside scoreboard syncing in `1b.2`), the cross-module class names drifted and became hard to follow:

- Scoreboard sync used `CatalogSyncPort` and `InProcessCatalogSyncAdapter`.
- Venue geocoding used `VenueGeocodingCatalogPort` and `InProcessVenueGeocodingCatalogAdapter`.

With a third flow (crest syncing) about to be added and more modules coming in Phases 3–4, inconsistent prefixes (`InProcess...`, `CatalogSync...` vs `VenueGeocodingCatalog...`) make the codebase harder to navigate and obscure the symmetrical architecture from [ADR 0007](0007-cross-module-sync-boundary-and-ingestion-transactions.md).

## Decision

Standardize a single symmetric naming formula for all `ingest → catalog` (and future cross-module) ports, adapters, and facades:

| Layer | Pattern | Examples |
| --- | --- | --- |
| Calling `application` | `<Flow>Service` | `ScoreboardIngestionService`, `VenueGeocodingService`, `CrestSyncService` |
| Calling `domain` (outbound port) | `<Entity><TargetModule>Port` | `ScoreboardCatalogPort`, `VenueCatalogPort`, `CrestCatalogPort` |
| Calling `infrastructure` (in-process adapter) | `<Entity><TargetModule>Adapter` | `ScoreboardCatalogAdapter`, `VenueCatalogAdapter`, `CrestCatalogAdapter` |
| Target `api` (public facade) | `<TargetModule><Group>Api` | `CatalogIngestionApi`, `CatalogEnrichmentApi` |
| Target `application` | `<TargetModule><Group>Service` | `CatalogIngestionService`, `CatalogEnrichmentService` |

- **Drop the `InProcess` prefix** for default monolith adapters; transport-specific prefixes (`Http...`, `Kafka...`) will only be added when out-of-process adapters are introduced in Phases 4–5.
- **Keep narrow per-entity ports** (`ScoreboardCatalogPort`, `VenueCatalogPort`, `CrestCatalogPort`) rather than a single monolithic `CatalogPort` so each service only depends on (and mocks) the 1–3 operations it needs.

## Alternatives considered

- **Keep existing names and only standardize new classes:** Leaves permanent naming drift between `1b.2` and `1b.3` right at the start of the codebase.
- **One unified `CatalogPort` / `CatalogAdapter` for all `ingest → catalog` calls:** Fewer files, but violates Interface Segregation and couples every `ingest` unit test to unrelated methods.

## Consequences & Trade-offs

- **Immediately scannable codebase:** Given any service name, the port, adapter, and target facade names are predictable without searching.
- **One-time small rename diff** across `ScoreboardCatalogPort`, `ScoreboardCatalogAdapter`, `VenueCatalogPort`, and `VenueCatalogAdapter`.

## What would make us revisit this?

- If a module needs two simultaneous adapter implementations for the same port (e.g., during a Phase 5 shadow-traffic migration), we can qualify the new implementation with its transport (`HttpVenueCatalogAdapter`) while keeping the interface name unchanged.
