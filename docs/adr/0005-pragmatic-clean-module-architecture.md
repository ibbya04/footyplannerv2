# 0005. Use Pragmatic Clean architecture inside each domain module

- **Status:** Accepted
- **Date:** 2026-11-29
- **Reversibility:** Moderate (easy to adjust per module early on; more tedious to refactor once many classes and ArchUnit rules exist)

## Context

In [ADR 0003](0003-modular-monolith-boundaries-with-archunit.md), we decided to structure FootyPlanner v2 as a single Gradle modular monolith under `com.footyplanner` with five domain modules (`catalog`, `ingest`, `trips`, `auth`, `notifications`) enforced by ArchUnit.

We now need a consistent internal structure for each module so that:
- Business logic (trip RBAC, kick-off clash detection, fixture diffing, itinerary rules) stays decoupled from Spring, HTTP, and PostgreSQL/PostGIS and can be unit-tested in milliseconds.
- Switching persistence or external API clients never leaks into core domain rules.
- ArchUnit has clear, mechanical dependency rules to enforce on every test run.
- We avoid over-engineered boilerplate ("interface soup") that slows down learning and development.

## Decision

Adopt a **Pragmatic Clean** package structure inside each module (`com.footyplanner.<module>.*`), scaled to the module's complexity:

- **`domain`**: Pure Java entities, value objects, invariants, domain events, and outbound port interfaces (e.g. `FixtureRepository`). **Zero framework imports** (no `org.springframework.*`, `jakarta.persistence.*`, or Jackson).
- **`application`**: Use-case orchestration services and `@Transactional` boundaries. Depends only on `domain`; receives outbound implementations via constructor injection against `domain` interfaces.
- **`api`**: Inbound adapters — REST controllers, request/response DTOs, validation, and any narrow public contract exposed to other modules. Calls `application` (and may reference `domain` types); never imports `infrastructure`.
- **`infrastructure`**: Outbound adapters — PostgreSQL/PostGIS repositories, ESPN/Photon HTTP clients, MinIO/S3, Redis, and message broker adapters. Implements `domain`/`application` interfaces and is kept package-private where possible.

Pragmatic guardrails:
1. **Skip `InputPort`, `OutputPort`, and `Presenter` ceremony:** `api` controllers call concrete `application` services directly and map to DTOs.
2. **Create interfaces only at real seams:** Define interfaces for I/O boundaries (databases, external APIs, messaging) or concrete unit-testing needs—not for every internal class.
3. **Use SLF4J directly** for logging rather than wrapping loggers.
4. **Scale to module size:** Only create packages when a module actually has code for them (e.g. `ingest` has no public visitor `api`).
5. **Cross-module encapsulation:** Modules may only interact through another module's public `api` or published domain events—never by importing another module's `application`, `domain`, or `infrastructure`.

## Alternatives considered

- **Classic layered architecture (`controller` → `service` → `repository`):** Familiar and minimal boilerplate, but business logic directly imports persistence entities and Spring/DB abstractions, making framework-free unit testing harder and coupling domain rules to the database schema.
- **Full textbook Clean / Hexagonal Architecture:** Adds dedicated `InputPort`, `OutputPort`, `Presenter`, and separate models at every boundary. Rejected because the extra indirection adds noise without proportional benefit at this scale.
- **Flat package per module (no internal layering):** Simplest initially, but allows controllers to call repositories directly and framework annotations to spread into core domain logic.

## Consequences & Trade-offs

- **Fast, isolated unit tests:** Domain and application logic can be tested with plain JUnit and lightweight in-memory fakes without booting Spring or Docker.
- **Clean persistence & microservice evolution:** Keeps our Phase 1a persistence choice (JPA vs jOOQ vs JDBC) isolated to `infrastructure` and makes Phase 5 service extraction straightforward.
- **Extra mapping code:** Keeping `domain` free of HTTP and database annotations means mapping between DTOs, domain models, and persistence rows—a deliberate trade-off for clearer boundaries.
- **Discipline required on JPA (if chosen in Phase 1a):** If we choose Spring Data JPA later, `@Entity` classes must live in `infrastructure` and map to `domain` models rather than annotating `domain` classes directly.

## What would make us revisit this?

- If mapping between `domain` and `infrastructure` models becomes disproportionately verbose for simple read-only endpoints (where pragmatic read-model projections returned directly for queries may be cleaner).
- If a module (such as `catalog` or `trips` in Phase 4) grows complex enough to warrant separating read queries from write commands (CQRS).
