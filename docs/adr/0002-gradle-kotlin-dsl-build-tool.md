# 0002. Use Gradle (Kotlin DSL) as the build tool

- **Status:** Accepted
- **Date:** 2026-11-28
- **Reversibility:** Moderate (straightforward to switch while v2 is a single modular monolith; higher friction once split into multiple services in Phase 5)

## Context

FootyPlanner v2 is a Java 21 / Spring Boot 3 backend that will start as a modular monolith and evolve across Phases 0–5 to include formatting (Spotless), separate fast unit tests and Docker-backed Testcontainers/WireMock integration tests, OpenAPI (and potentially jOOQ) code generation, and eventually multiple independently deployable microservices in one repository.

We need a build tool that handles dependency management, reproducible local/CI builds, test separation, and multi-project scaling cleanly.

## Decision

Use **Gradle with the Kotlin DSL (`build.gradle.kts`)** and the checked-in Gradle wrapper (`./gradlew`).

Key reasons:

1. **Prior familiarity:** Builds on existing experience with Gradle from a previous role, reducing friction while learning Spring Boot, PostGIS, and distributed systems concepts.
2. **Faster, incremental builds:** Gradle's persistent daemon and task input/output caching skip unchanged compilation, formatting, and test work, keeping the local feedback loop fast as the codebase and test suite grow.
3. **Readability and wiring ergonomics:** The Kotlin DSL is concise, statically typed (with IDE autocomplete), and much cleaner than XML when wiring up Spotless formatting, custom test tasks (`test` vs. `integrationTest`), code generation, and shared build configuration across future Phase 5 microservices (via version catalogs and convention plugins).
4. **Built-in Java toolchain enforcement:** `java { toolchain { languageVersion = 21 } }` pins the exact JDK version across local machines and CI regardless of `JAVA_HOME`.

## Alternatives considered

- **Apache Maven (`pom.xml`):** Industry standard with a rigid, predictable lifecycle and virtually no build-script "magic". Rejected for now because XML becomes verbose quickly when adding formatting, Failsafe integration tests, and codegen, lacks built-in task-level incremental caching, and is less ergonomic to share across multiple Phase 5 services.

## Consequences & Trade-offs

- **Cleaner, faster builds:** Concise build scripts, fast incremental reruns, and a smooth path to multi-project builds in Phase 5.
- **Discipline required to avoid build-script complexity:** Because `build.gradle.kts` is executable code, we must keep build logic declarative and avoid ad-hoc imperative scripting that breaks caching or becomes hard to debug.
- **Daemon & upgrade overhead:** The Gradle daemon uses extra local RAM (and occasionally needs `./gradlew --stop`), and major Gradle upgrades require paying attention to deprecations more frequently than Maven.

## What would make us revisit this?

If Gradle plugin incompatibilities, Kotlin DSL friction, or build-script debugging start consuming disproportionate time compared to actual backend learning—especially before Phase 5's multi-service split, while migration back to Maven is still cheap.
