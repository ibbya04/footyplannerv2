# 0003. Single Gradle module with ArchUnit for modular monolith boundaries

- **Status:** Accepted
- **Date:** 2026-11-28
- **Reversibility:** Easy (two-way door — test-time dependency only; easy to switch to Spring Modulith or split packages into Gradle subprojects later)

## Context

FootyPlanner v2 is a Java 21 / Spring Boot 3 backend starting as a modular monolith with the goal of extracting independent microservices in Phase 5. To make that transition clean, the monolith must be organized into strictly separated domain modules (`catalog`, `ingest`, `trips`, `auth`, `notifications`) without leaking internal classes or creating cyclic dependencies. We also want to enforce internal design patterns (Pragmatic Clean layering: `api` / `application` / `domain` / `infrastructure`) within each module.

## Decision

Keep the monolith as a **single Gradle module (`:backend`)** and use **ArchUnit (`archunit-junit5`)** tests to enforce both inter-module boundaries and intra-module layering on every test run.

Key reasons:

1. **Prior familiarity:** Builds on previous experience with ArchUnit, keeping setup fast and readable.
2. **Fine-grained control:** Lets us write explicit rules tailored to our needs—module isolation, cycle freedom, and internal Pragmatic Clean layering—rather than relying on a framework's opinionated automatic verification.
3. **Avoids premature multi-module overhead:** Keeps a single `build.gradle.kts` while domain boundaries are still evolving in Phases 0–4, and avoids pulling in Spring Modulith's runtime abstractions (such as its Event Publication Registry) so we can build and learn patterns like the Transactional Outbox ourselves in Phase 4.

## Alternatives considered

- **Plain packages (convention only):** Zero setup, but provides no automated guardrails against accidental cross-module imports before Phase 5.
- **Spring Modulith:** Wraps ArchUnit with convention-based verification, `@ApplicationModuleTest`, and an optional Event Publication Registry. Rejected for now in favour of explicit, transparent ArchUnit rules with zero framework magic.
- **Multi-module Gradle subprojects from day 1 (`:catalog`, `:trips`, etc.):** Enforces module dependencies at compile time, but adds upfront build boilerplate and friction while the domain is still taking shape.

## Consequences & Trade-offs

- **More test code to write and maintain:** We must explicitly author and update ArchUnit rules for each boundary and layering pattern we want enforced.
- **No automatic Spring context slicing:** Unlike Spring Modulith's `@ApplicationModuleTest`, tests that need Spring beans will use standard Spring Boot test slices (`@WebMvcTest`, `@JdbcTest`, etc.) or full context tests.
- **Code boundaries only (not database boundaries):** ArchUnit inspects Java bytecode and cannot prevent cross-module SQL `JOIN`s, foreign keys, or shared `@Transactional` writes. Database isolation will be enforced separately via per-module PostgreSQL schemas in Phase 1a.

## What would make us revisit this?

- If maintaining custom ArchUnit rules becomes repetitive or we want Spring Modulith's `@ApplicationModuleTest` context slicing.
- When we reach Phase 5 and intentionally promote individual domain packages into separate Gradle subprojects / deployable services.
