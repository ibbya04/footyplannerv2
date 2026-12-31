# FootyPlanner v2 — Phased Roadmap

Each **Phase** is broken into **Chunks** (`1a`, `1b`, `1c`), which break into PR-sized **Slices** (`1b.1`, `1b.2`, `1b.3`) run through the **6-Step Loop** in [PLAN.md](PLAN.md), and concrete **Tasks** inside each slice. Infrastructure is only added when a phase gives it a concrete job to do. Estimated dates and just-in-time study topics are tracked in [TIMELINE.md](TIMELINE.md).

---

## Phase 0 — Foundation & Local Production-Like Sandbox *(Complete)*

**Goal:** Establish the Java 21 / Spring Boot 3 modular monolith skeleton, local Docker environment, and test harness.

- [x] **0a. Workspace & project setup:** Repo layout & build tool (ADRs 0001–0002), Spring Boot 3, Java 21, Spotless formatting, Pragmatic Clean module packages (`catalog`, `ingest`, `trips`, `auth`, `notifications`), and ArchUnit boundaries (ADRs 0003, 0005).
- [x] **0b. Local infrastructure & testing foundation:** Multi-arch `docker-compose.yml` (PostgreSQL + PostGIS, ADR 0004), Flyway baseline migration (`V1` PostGIS + 5 module schemas), Spring Actuator health probes, and a working **Testcontainers** integration test baseline (MinIO deferred to Phase 1b).

**Done when:** Tests boot a real Postgres+PostGIS container via Testcontainers, apply Flyway migrations, and pass; the app starts locally with `/actuator/health` green.

---

## Phase 1 — Core Domain Monolith (Fixtures, Geo Search & Ingestion)

**Goal:** Reach functional parity with v1's map and ingestion on Spring Boot + PostGIS, with real resilience and server-side spatial search.

- [x] **1a. Core database schema & PostGIS model:** Decide persistence library (ADR 0006); Flyway migrations for `competitions`, `teams`, `venues`, `venue_overrides`, `fixtures`, `fixture_changes`, plus spatial geography columns and `GiST` indexes.
- [x] **1b. Ingestion pipeline & WireMock test harness:**
  - [x] **1b.1** Port ESPN & Photon HTTP clients (`RestClient`) + offline WireMock tests (including 403/429/503, timeouts, and malformed JSON).
  - [x] **1b.2** Idempotent diff/upsert pipeline (`ingest.application` + `catalog.api` write boundary) and `fixture_changes` tracking.
  - [x] **1b.3** Decoupled enrichment jobs: venue geocoding (`PhotonGeocoderClient`) & crest copying to MinIO/S3 (ADRs 0008–0010, `V4` migration, MinIO in `docker-compose.yml`).
  - [x] **1b.4** End-to-end offline integration tests with Testcontainers + WireMock.
- [x] **1c. Upstream resilience & scheduling:**
  - [x] **1c.1** Add **Resilience4j** (circuit breaker, retry with jitter, rate limiter) across ESPN, Photon, and Crest CDN (ADR 0011).
  - [x] **1c.2** Build scheduler and durable queue orchestrators for rolling sweeps, live refreshes, and enrichment loops (ADR 0012).
  - [x] **1c.3** Integration tests for resilience policies, orchestrator queue invariants, and `/actuator/health` against slow & failing WireMock stubs.
- [ ] **1d. Catalog & Geospatial REST API:** Build `/api/v1/fixtures`, `/api/v1/competitions`, `/api/v1/status` with PostGIS radius & viewport queries, server-side pagination/filtering, RFC 7807 `ProblemDetail` errors, and OpenAPI docs.
  - [x] **1d.1** Core catalog read API (`/api/v1/competitions`, `/api/v1/fixtures`, `/api/v1/fixtures/{id}`), joined `FixtureView` read projections, offset pagination, half-open UTC date bounds, direct crest URLs, and RFC 7807 `ProblemDetail` errors (ADR 0013).
  - [x] **1d.2** PostGIS radius & viewport spatial search + `/api/v1/status` across the `catalog` ↔ `ingest` boundary (ADR 0014).
  - [ ] **1d.3** OpenAPI 3 spec (`springdoc-openapi`) & full-stack HTTP Testcontainers integration tests.
- [ ] **1e. Frontend integration:** Point the existing React app (`frontend/`) at the Spring Boot API using OpenAPI-generated TypeScript types.

**Done when:** You can browse live-ingested European fixtures on the map powered by Spring Boot + PostGIS + MinIO, with full Testcontainers + WireMock coverage.

---

## Phase 2 — Observability, Load Testing & Performance Optimization

**Goal:** Learn to see inside a running production system, find real bottlenecks under load, and prove optimizations with numbers.

- [ ] **2a. The three pillars locally:** Add structured JSON logging with Trace IDs, Micrometer → **Prometheus + Grafana**, and **OpenTelemetry → Jaeger** to `docker-compose.yml`.
- [ ] **2b. Baseline load tests & SQL tuning:** Write **k6** scripts simulating browsing + Saturday matchday peaks; analyze queries with `EXPLAIN ANALYZE`; tune indexes, **HikariCP** pool settings, and Java 21 virtual threads.
- [ ] **2c. Multi-tier caching with Redis:** Add Redis cache-aside for hot fixture ranges & competitions, event/write-driven cache invalidation when ingestion updates fixtures, and measure hit ratios and p99 latency drops.
- [ ] **2d. Controlled failure drills:** Deliberately slow down WireMock ESPN, stop Redis, and cap DB connections under load; verify graceful degradation, metrics, and alert thresholds.

**Done when:** Grafana displays RED metrics, JVM/HikariCP health, cache hit rate, and ingestion lag; before/after k6 benchmark numbers are documented.

---

## Phase 3 — Identity, Security & Collaborative Trips

**Goal:** Master authentication, authorization, multi-user transactional writes, and concurrency control.

- [ ] **3a. Authentication & security internals:** Configure **Spring Security** (`SecurityFilterChain`), password hashing (Argon2/BCrypt), asymmetric JWT access tokens + rotating revocable refresh tokens (and optional OAuth2 login).
- [ ] **3b. User trips & calendar feeds:** Build account-owned saved trips and `.ics` trip feeds (no legacy anonymous trip migration needed).
- [ ] **3c. Group collaboration & concurrency:** Add trip collaborators with RBAC (`OWNER` / `EDITOR` / `VIEWER`), invite tokens, fixture voting/notes, and **optimistic locking (`@Version`)** verified by concurrent-write tests.
- [ ] **3d. Groundhopping passport:** Attended-match logging and personal travel/stadium statistics backed by optimized SQL aggregations / materialized views.

**Done when:** Multiple users can safely co-edit trips with tested 401/403 enforcement, token rotation, and conflict handling on simultaneous updates.

---

## Phase 4 — Event-Driven Architecture, Alerts & Real-Time Features

**Goal:** Decouple modules with asynchronous events, guarantee reliable delivery, and stream live updates across replicas.

- [ ] **4a. Message broker & Transactional Outbox:** Add **Kafka (or RabbitMQ)** to Docker Compose; implement the **Transactional Outbox** pattern in Ingestion so DB writes and published `FixtureChanged` / `ScoreUpdated` events never drift.
- [ ] **4b. Automated clash detection:** Trips module consumes `FixtureChanged`, recalculates itinerary clashes for affected upcoming trips, and emits `TripClashDetected`.
- [ ] **4c. Notification engine:** Watchlists, user preferences, consumer idempotency, deduplication, retry + **Dead-Letter Queue (DLQ)**, in-app alert inbox, and local email testing via **Mailpit**.
- [ ] **4d. Real-time live scores (SSE):** Stream live score updates over SSE backed by **Redis Pub/Sub**, verified while running 2 backend instances behind a proxy.
- [ ] **4e. Trip optimizer:** Cached venue travel-time matrix + feasible multi-match itinerary generator for a given base place and dates.

**Done when:** Simulating a moved kick-off in WireMock flows end-to-end (Ingest → Outbox → Broker → Clash Re-check → Email in Mailpit + In-App Alert) as one connected trace in Jaeger.

---

## Phase 5 — Microservices Extraction & Production Deployment

**Goal:** Experience real distributed systems by peeling modules out into independent deployables without breaking the system.

- [ ] **5a. API Gateway:** Put **Spring Cloud Gateway** in front with centralized routing, Redis-backed distributed rate limiting, and JWKS JWT verification.
- [ ] **5b. First extraction — Notification Service:** Peel out Notifications first (pure async consumer = lowest-risk split); give it its own DB, Dockerfile, and contract tests.
- [ ] **5c. Second extraction — Ingestion Service:** Isolate upstream polling, Resilience4j policies, and MinIO uploads into its own service + DB.
- [ ] **5d. Third extraction — Auth Service (optional):** Separate identity issuing (JWKS endpoint) from downstream resource servers.
- [ ] **5e. Production readiness & deployment:** Multi-stage Docker builds, graceful shutdown, CI/CD pipeline, Infrastructure as Code (**Terraform**), and deployment to your Ubuntu server / VPS or k3s environment.

**Done when:** Independent services run behind the gateway, survive single-service restarts gracefully, and produce unified distributed traces across every network hop.
