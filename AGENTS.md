# FootyPlanner v2

A European football travel planner rebuilt from the ground up as a hands-on learning platform for Java 21, Spring Boot 3, PostgreSQL + PostGIS, observability, performance optimization, and microservices.

- **Roadmap:** Tracked in [docs/ROADMAP.md](docs/ROADMAP.md).
- **Architecture plan & ways of working:** Read [docs/PLAN.md](docs/PLAN.md) before starting any chunk.
- **Architecture decisions:** Recorded in [docs/adr/](docs/adr/README.md).
- **Domain terminology:** Defined in [GLOSSARY.md](GLOSSARY.md).

## Layout

- `backend/` (coming in Phase 0a): Java 21 / Spring Boot 3 modular monolith managed by Gradle (Kotlin DSL).
- `frontend/`: React/Vite map UI carried over from v1 (dormant until Phase 1e, when it switches to an OpenAPI-generated client).
- `packages/shared/`: Shared frontend TypeScript helpers (geo, travel, ICS).
- `reference-data/`: Salvaged v1 ESPN JSON fixtures and venue override SQL used as input for Phase 1.
- `docs/`: `PLAN.md` and `adr/`.

## Terminology

Work hierarchy: **Phase** (`Phase 1`) → **Chunk** (`1b`) → **Slice** (`1b.2`, one PR-sized vertical unit) → **Task** (concrete deliverable inside a slice). **Steps 1–6** refer exclusively to the 6-Step Loop below.

## Collaboration Guardrails

Follow the **6-Step Chunk Loop** in `docs/PLAN.md`:
1. Scope the chunk (mini-spec).
2. Explore design, trade-offs, reversibility, and under-the-hood mechanics before writing code.
3. User drafts the ADR first for non-trivial decisions, then refine together.
4. User specifies the test matrix & failure modes before code is written (optional hands-on coding slice only when desired).
5. AI implements production code & tests strictly to the user's spec and test matrix without unapproved abstractions or silent dependencies.
6. Active diff review against spec, test matrix & ADR with "What breaks if..." failure scenarios.

### ADR Immutability
- **Never edit an `Accepted` ADR's body.** Once an ADR in `docs/adr/` is `Accepted`, treat it as immutable history.
- To change or refine a past decision, create a **new** numbered ADR. The only permitted edit to an `Accepted` ADR is updating its `Status` line (e.g., `Superseded by NNNN`) or fixing broken links/typos. Only `Proposed` ADRs may be freely edited.
