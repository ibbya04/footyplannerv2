# 0006. Use Spring JdbcClient (plain JDBC) for database persistence

- **Status:** Accepted
- **Date:** 2026-12-02
- **Reversibility:** Moderate (Easy per module — isolated behind `domain` repository interfaces inside each module's `infrastructure` package per [ADR 0005](0005-pragmatic-clean-module-architecture.md); effort scales only with the number of repository classes to rewrite)

## Context

In [ADR 0004](0004-postgresql-with-postgis.md) we chose PostgreSQL + PostGIS with per-module schemas (`catalog`, `ingest`, `trips`, `auth`, `notifications`), and in [ADR 0005](0005-pragmatic-clean-module-architecture.md) we adopted Pragmatic Clean architecture inside each module so `domain` remains free of framework annotations.

We now need to choose the Java persistence layer for Phase 1a and beyond. Our workload includes:
- PostGIS spatial queries (`ST_DWithin`, `ST_MakeEnvelope`) against `geography(Point, 4326)` columns with `GiST` indexes.
- Bulk idempotent upserts (`INSERT ... ON CONFLICT DO UPDATE`) during ESPN/Photon ingestion.
- Explicit SQL inspection and tuning (`EXPLAIN (ANALYZE, BUFFERS)`) in Phase 2b.
- Transactional multi-user writes, optimistic locking, and a Transactional Outbox in Phases 3–4.
- A primary learning goal of deeply understanding SQL and what happens under the hood between Java and PostgreSQL rather than hiding it behind ORM magic.

## Decision

Use **Spring's `JdbcClient` (and `JdbcTemplate` where batch updates are needed)** via `spring-boot-starter-jdbc` as our default persistence layer across modules.

Key reasons:

1. **Direct SQL learning & zero black boxes:** Every query, join, upsert, index hint, and optimistic-locking check (`WHERE id = ? AND version = ?`) is written explicitly in PostgreSQL SQL—making it clear what runs against the database and making Phase 2b `EXPLAIN ANALYZE` tuning straightforward.
2. **First-class PostgreSQL & PostGIS ergonomics:** Native support for `INSERT ... ON CONFLICT DO UPDATE`, `RETURNING`, CTEs, `FOR UPDATE SKIP LOCKED` (for queues/outbox), and PostGIS functions without fighting an ORM's entity lifecycle or dropping down to awkward native-query escape hatches.
3. **Clean fit with Pragmatic Clean ([ADR 0005](0005-pragmatic-clean-module-architecture.md)):** `RowMapper` maps query results directly into pure Java `domain` records/classes inside `infrastructure`—no parallel `@Entity` hierarchy or JPA annotations to maintain.
4. **Minimal overhead & zero extra dependencies:** `spring-boot-starter-jdbc` is already in `build.gradle.kts`, includes HikariCP connection pooling and prepared statements, adds no build-time codegen step, and carries zero ORM runtime overhead (no persistence context, dirty checking, or lazy-loading proxies).

## Alternatives considered

- **Spring Data JPA (Hibernate + Hibernate Spatial):** Industry-standard ORM with automatic CRUD, `@Version` optimistic locking, and dirty checking for complex object graphs. Rejected as our default because it hides SQL behind a Persistence Context, makes bulk `ON CONFLICT` upserts and PostGIS queries awkward, introduces proxy/lazy-loading N+1 pitfalls, and requires maintaining separate `@Entity` classes in `infrastructure` to respect ADR 0005.
- **jOOQ:** Generates a type-safe Java SQL DSL directly from the PostgreSQL/Flyway schema, giving compile-time verification of column names and types while staying SQL-first. Rejected for now to avoid build-time code generation complexity while we focus on learning raw PostgreSQL SQL directly; easy to adopt later if string-based SQL becomes painful.
- **Spring Data JDBC (`CrudRepository`):** Lighter than JPA (no lazy loading or persistence context) while generating simple CRUD queries automatically. Rejected as the primary approach because our goal is to write and read SQL directly, and spatial/upsert queries would still require custom `@Query` SQL anyway.

## Consequences & Trade-offs

- **We lose ORM conveniences:** No automatic CRUD generation, no dirty checking, no automatic cascade saves across parent/child aggregates, and no `@Version` annotation magic—we must write SQL statements, `RowMapper` implementations, and explicit version checks (`UPDATE ... WHERE id = ? AND version = ?`) ourselves.
- **No compile-time SQL verification:** SQL lives in Java text blocks (`"""..."""`), so typos or schema renames are caught at test time rather than compile time. We mitigate this by testing every repository against a real PostgreSQL + PostGIS instance via **Testcontainers** (`./gradlew integrationTest`).
- **No automatic transaction-scoped cache:** Unlike Hibernate's first-level cache, calling a lookup query repeatedly in a loop inside one transaction will hit the database every time. We must consciously write `JOIN`s or `ANY(?)` batch queries instead of looping.
- **More boilerplate for write-heavy aggregates:** In Phase 3 (collaborative trips with collaborators, votes, and notes), mapping and saving multi-table aggregates manually will take more code than an ORM would.

## What would make us revisit this?

- If dynamic filtering/sorting queries in Phase 1d (or schema refactors across many queries) make raw SQL text blocks error-prone, we can introduce **jOOQ** for compile-time type-safe SQL without changing our domain or Flyway schema.
- If multi-table write aggregates in Phase 3 (`trips`) create disproportionate `RowMapper`/SQL boilerplate—or if we deliberately want hands-on Hibernate experience—we can adopt **Spring Data JPA** inside a single module's `infrastructure` package without affecting `catalog` or `ingest`.
