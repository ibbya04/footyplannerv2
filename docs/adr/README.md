# Architecture Decision Records (v2)

Short records of the architectural decisions shaping FootyPlanner v2: context, decision, alternatives, trade-offs, reversibility, and triggers to revisit. One file per decision, numbered in order. Reversed decisions get a new superseding ADR while the old one stays for history.

| #                                                          | Decision                                       | Status   | Reversibility |
| ---------------------------------------------------------- | ---------------------------------------------- | -------- | ------------- |
| [0001](0001-separate-repository-for-v2.md)                 | Separate repository for FootyPlanner v2        | Accepted | Moderate      |
| [0002](0002-gradle-kotlin-dsl-build-tool.md)               | Use Gradle (Kotlin DSL) as the build tool      | Accepted | Moderate      |
| [0003](0003-modular-monolith-boundaries-with-archunit.md)  | Single Gradle module with ArchUnit boundaries  | Accepted | Easy          |
| [0004](0004-postgresql-with-postgis.md)                    | Use PostgreSQL with PostGIS as primary DB      | Accepted | Expensive     |
| [0005](0005-pragmatic-clean-module-architecture.md)        | Pragmatic Clean architecture inside modules    | Accepted | Moderate      |
| [0006](0006-spring-jdbc-client-for-persistence.md)         | Use Spring JdbcClient (plain JDBC) persistence | Accepted | Moderate      |
| [0007](0007-cross-module-sync-boundary-and-ingestion-transactions.md) | Cross-module sync via ports, `api` facades, and module-owned transactions | Accepted | Easy          |
| [0008](0008-decoupled-enrichment-jobs.md)                  | Decoupled enrichment jobs for venue geocoding and crest syncing | Accepted | Easy          |
| [0009](0009-s3-compatible-crest-storage-with-aws-sdk-v2.md) | S3-compatible crest storage with MinIO and AWS SDK for Java v2 | Accepted | Moderate      |
| [0010](0010-cross-module-port-and-adapter-naming-convention.md) | Consistent naming convention for cross-module ports and adapters | Accepted | Easy          |
| [0011](0011-upstream-resilience-with-resilience4j.md)      | Upstream HTTP resilience with Resilience4j     | Accepted | Moderate      |
| [0012](0012-ingestion-scheduling-and-queue-orchestration.md) | Ingestion scheduling and queue orchestration | Accepted | Moderate      |
| [0013](0013-catalog-read-api-contract-and-projections.md)  | Catalog read API contract, projections, and error handling | Accepted | Moderate      |
| [0014](0014-spatial-fixture-search-and-status-boundary.md) | Spatial fixture search and `/api/v1/status` boundary | Accepted | Moderate      |

## Template

```markdown
# NNNN. Title

- **Status:** Proposed | Accepted | Superseded by NNNN
- **Date:** YYYY-MM-DD
- **Reversibility:** Easy (two-way door) | Moderate | Expensive (one-way door)

## Context

What problem are we solving right now, and what constraints apply?

## Decision

What are we choosing to do, and why?

## Alternatives considered

What else could we have chosen, and why did we reject it for now?

## Consequences & Trade-offs

What becomes easier, what becomes harder, and what risks are we accepting?

## What would make us revisit this?

Concrete trigger or signal that would justify changing course later.
```
