# 0004. Use PostgreSQL with PostGIS as the primary database

- **Status:** Accepted
- **Date:** 2026-11-29
- **Reversibility:** Expensive (one-way door for PostgreSQL once migrations, schemas, and SQL queries exist; moderate for PostGIS itself)

## Context

FootyPlanner v2 needs a primary database that supports several distinct workloads across Phases 0–5: server-side geospatial fixture discovery (radius search, map viewport queries, nearest venues), relational integrity across competitions/teams/venues/fixtures, multi-user collaborative trips with concurrency control, a Transactional Outbox for event-driven alerts, and clean data isolation as the modular monolith eventually splits into microservices.

We also want a database that is straightforward to reason about, inspect (`EXPLAIN ANALYZE`), and pair with whichever Java persistence layer (JPA/Hibernate, jOOQ, or Spring Data JDBC / `JdbcClient`) we select in Phase 1a.

## Decision

Use **PostgreSQL** with the **PostGIS** extension as the primary relational and geospatial database, with per-module schemas (`catalog`, `ingest`, `trips`, `auth`, `notifications`) inside a single instance during the modular monolith phases.

Key reasons:

1. **First-class geospatial support via PostGIS:** Native `geography(Point, 4326)` columns, `GiST` spatial indexes, index-backed radius search (`ST_DWithin`), viewport queries (`ST_MakeEnvelope`), and K-nearest-neighbour ordering (`<->`) work cleanly — including on nullable `location` columns for venues awaiting geocoding.
2. **Easy to understand and inspect:** Standard relational modeling, transparent `EXPLAIN (ANALYZE, BUFFERS)` query plans, transactional DDL for safe Flyway migrations, and clean schema-per-module boundaries.
3. **Flexible across Java persistence options:** PostgreSQL has first-class support across Spring Data JPA (Hibernate), jOOQ (free Apache 2.0 license for Postgres), and Spring Data JDBC / `JdbcClient`, keeping our Phase 1a persistence choice open.
4. **Fits the full roadmap without a second database:** ACID transactions and `@Version` optimistic locking for collaborative trips, atomic Transactional Outbox writes, `JSONB` for semi-structured payloads, and materialized views for the Groundhopping Passport.

## Alternatives considered

- **Plain PostgreSQL (no PostGIS, `lat`/`lng` + Haversine):** Simpler Docker image and zero spatial type-mapping friction, and fast enough for a few thousand European venues. Rejected because it requires manual bounding-box + Haversine SQL, lacks index-backed nearest-neighbour queries, and misses the goal of learning a real production spatial stack.
- **MySQL 8 / MariaDB:** Built-in `POINT` and `SPATIAL INDEX` support. Rejected because MySQL's spatial indexes require `NOT NULL` + explicit `SRID` (awkward for ungeocoded venues), `ST_Distance_Sphere` cannot use the spatial index without manual bounding-box prefiltering, there is no index-backed KNN operator, and non-transactional DDL makes failed migrations messier.
- **SQLite / Cloudflare D1 (v1 approach):** Zero-ops and cheap for read-heavy edge apps. Rejected due to single-writer locking, limited spatial indexing, and poor fit for learning connection pooling, concurrency tuning, and multi-service backend architecture.
- **MongoDB (`2dsphere`):** Built-in geospatial indexing and flexible documents. Rejected because FootyPlanner's core domain is heavily relational (fixtures, venue overrides, collaborative trips, RBAC, votes) and relies on ACID joins, SQL query plans, and the Transactional Outbox pattern.

## Consequences & Trade-offs

- **Operational overhead:** Unlike SQLite/D1, PostgreSQL is a stateful server to run locally via Docker/Testcontainers and host, back up, and upgrade in production (with PostGIS version compatibility to keep in mind on major upgrades).
- **Connection & MVCC awareness required:** Postgres forks one OS process per connection (requiring disciplined HikariCP pool sizing and potentially PgBouncer later) and uses MVCC `autovacuum` (worth monitoring on high-churn tables like live fixture scores and the outbox table).
- **PostGIS mapping friction in Java:** While PostgreSQL itself works seamlessly with JPA, jOOQ, and JDBC, PostGIS `geography` columns aren't native JDBC types — we'll handle them via `hibernate-spatial` + JTS, jOOQ custom bindings/SQL, or native SQL functions (`ST_MakePoint`, `ST_DWithin`) depending on our Phase 1a persistence ADR.
- **Coordinate order & type traps:** PostGIS expects `(longitude, latitude)` rather than `(lat, lon)`, and we must use `geography(Point, 4326)` (metres) rather than `geometry(Point, 4326)` (degrees) for distance calculations.

## What would make us revisit this?

- If PostGIS adds disproportionate Java/ORM mapping or upgrade friction relative to the number of venues, we could drop PostGIS and fall back to plain PostgreSQL `lat`/`lng` columns with bounding-box + Haversine queries without changing the database engine.
- Moving off PostgreSQL itself would only be justified if the project's goals fundamentally shifted toward a zero-ops serverless/edge deployment (like v1).
