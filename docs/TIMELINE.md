# FootyPlanner v2 — Learning & Delivery Timeline

Estimated schedule for [ROADMAP.md](ROADMAP.md), grounded in the actual pace of **Phase 0** (**Nov 27 – Dec 1, 2026**: 5 calendar days for 2 chunks, 5 ADRs, and LearnHarness / background study).

- **Assumed pace:** ~4–5 evening/weekend sessions per week (~2–3 days for lighter chunks, ~4–7 days for concept-heavy chunks that require LearnHarness + YouTube/reading upfront).
- **Target span:** ~17 weeks (**Nov 27, 2026 → Mar 30, 2027**), including a Dec 23 – Jan 1 holiday breather.
- **Study rule:** Study **just-in-time** (only the next 1–2 chunks) so concepts stick when immediately applied in code.

---

## Phase-by-Phase Schedule

| Phase & Window | Chunk Schedule | Study in LearnHarness / YouTube *just before* |
| --- | --- | --- |
| **Phase 0 — Foundation** *(Nov 27 – Dec 1, 2026)* ✅ | **0a** Nov 27–29 · Gradle, Spring Boot 3, Spotless, ArchUnit, ADRs 0001–0005<br>**0b** Nov 30–Dec 1 · Docker Compose PostGIS, Flyway baseline, Testcontainers | Gradle Kotlin DSL, Pragmatic Clean & Dependency Inversion, ArchUnit, PostgreSQL schemas & PostGIS basics, Docker Compose, Testcontainers. |
| **Phase 1 — Core Monolith** *(Dec 2 – Dec 22, 2026)* | **1a** Dec 2–5 · Persistence ADR 0006 + PostGIS schema<br>**1b** Dec 6–10 · ESPN/Photon ingestion + MinIO/S3 + WireMock<br>**1c** Dec 11–14 · Resilience4j + scheduling<br>**1d** Dec 15–18 · Catalog & Geo REST API + OpenAPI<br>**1e** Dec 19–22 · React frontend switchover | PostGIS `geography(Point, 4326)` & `GiST` indexes, JPA vs jOOQ vs JDBC, Spring `RestClient`, WireMock, Resilience4j (circuit breaker, retry, rate limiter), RFC 7807 `ProblemDetail` & OpenAPI. |
| *Holiday breather* *(Dec 23 – Jan 1)* | Optional light reading or deploying Phase 1 monolith to Ubuntu laptop | — |
| **Phase 2 — Observability & Perf** *(Jan 2 – Jan 18, 2027)* | **2a** Jan 2–6 · Structured logs, Prometheus/Grafana, OTel/Jaeger<br>**2b** Jan 7–10 · k6 load tests, `EXPLAIN ANALYZE`, HikariCP, virtual threads<br>**2c** Jan 11–14 · Redis cache-aside & invalidation<br>**2d** Jan 15–18 · Controlled failure drills | OpenTelemetry tracing, Prometheus RED metrics, Postgres `EXPLAIN (ANALYZE, BUFFERS)`, HikariCP pool sizing, Java 21 virtual threads, Redis caching & invalidation pitfalls. |
| **Phase 3 — Auth & Trips** *(Jan 19 – Feb 8, 2027)* | **3a** Jan 19–25 · Spring Security, Argon2/BCrypt, JWT/JWKS, refresh rotation<br>**3b** Jan 26–29 · Account trips + `.ics` feeds<br>**3c** Jan 30–Feb 4 · Group RBAC, invites, voting, `@Version` optimistic locking<br>**3d** Feb 5–8 · Groundhopping passport + SQL aggregations / materialized views | Spring `SecurityFilterChain` internals, password hashing (Argon2/BCrypt), asymmetric JWT/JWKS & refresh token reuse detection, optimistic vs pessimistic locking, Postgres materialized views. |
| **Phase 4 — Events & Live** *(Feb 9 – Mar 5, 2027)* | **4a** Feb 9–14 · Kafka/RabbitMQ ADR + Transactional Outbox<br>**4b** Feb 15–18 · Automated trip clash detection<br>**4c** Feb 19–24 · Notification engine, deduplication, DLQ, Mailpit<br>**4d** Feb 25–28 · Live scores SSE + Redis Pub/Sub across 2 replicas<br>**4e** Mar 1–5 · Trip optimizer + cached venue travel matrix | Kafka vs RabbitMQ, Transactional Outbox pattern, idempotent consumers & Dead-Letter Queues (DLQs), Server-Sent Events (SSE) + Redis Pub/Sub fan-out. |
| **Phase 5 — Microservices & Deploy** *(Mar 6 – Mar 30, 2027)* | **5a** Mar 6–10 · Spring Cloud Gateway + Redis rate limiting + JWKS<br>**5b** Mar 11–15 · Extract Notification Service<br>**5c** Mar 16–20 · Extract Ingestion Service<br>**5d** Mar 21–24 · Extract Auth Service *(optional)*<br>**5e** Mar 25–30 · CI/CD, Terraform, Ubuntu server / VPS / k3s deploy | API Gateway patterns, token-bucket distributed rate limiting, contract testing, multi-stage Docker builds, GitHub Actions, Terraform basics. |

---

## Key Milestones

- **Dec 22, 2026 (End of Phase 1):** Working live-ingested European fixture map running on Spring Boot + PostGIS (functional parity with v1).
- **Jan 18, 2027 (End of Phase 2):** Full local observability stack + documented before/after k6 & SQL benchmarks.
- **Feb 8, 2027 (End of Phase 3):** Multi-user authenticated collaborative trips + Groundhopping Passport.
- **Mar 5, 2027 (End of Phase 4):** End-to-end event-driven alerts, live SSE scores across replicas, and Trip Optimizer.
- **Mar 30, 2027 (End of Phase 5):** Extracted microservices behind an API Gateway deployed to production.
