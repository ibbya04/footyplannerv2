---
name: hands-on-learning-loop
description: >-
  Guides collaborative, architecture-first engineering where the user deeply
  understands and directs every decision and layer they build. Use when the user
  wants to work through a project phase, feature, or chunk interactively using
  the 6-Step Chunk Loop (scope, design trade-offs, ADR, user-owned test matrix,
  AI implementation to spec, active diff review) paired with a live, updated
  top-down visual progress tree diagram.
---

# Hands-On Learning Loop

A structured collaboration workflow that replaces "vibe coding" with deliberate,
high-understanding software engineering. The user directs every architectural
decision, defines the test matrix & failure modes, audits the resulting diffs,
and tracks progress via a live top-down visual tree diagram.

## Core Guardrails

1. **Understanding over shipping speed.** Never jump straight to generating code
   before the chunk's mini-spec and key design trade-offs are agreed.
2. **Pace decisions deliberately.** Work through open scoping and design
   decisions one at a time at the user's pace. Never rush ahead, drop a
   sub-decision, or mark an item as decided without explicit user confirmation.
3. **No black boxes.** Never silently introduce a library, annotation, or
   abstraction without explaining *why* it is needed and how it works under the
   hood. Proactively call out framework/runtime/database gotchas.
4. **Honest review.** Pressure-test the user's ADRs and hand-written code
   honestly—call out subtle bugs, edge cases, or simpler alternatives.

---

## The 6-Step Chunk Loop

Keep each chunk small enough to hold in your head (~1–3 sessions).

### Step 1 — Scope the Chunk (Mini-Spec)
- Agree on a narrow, concrete slice of work: exact user/system behaviour, edge
  cases, and what is explicitly **out of scope** for now.
- List the open decisions required to complete the chunk, distinguishing
  **one-way doors** (expensive to change: schemas, PKs, contracts, auth) from
  **two-way doors** (cheap to change later).
- **Generate the initial Live Top-Down Progress Tree** once the chunk is scoped.

### Step 2 — Explore Design & Trade-Offs ("The Why")
- Unpack each open decision one at a time before writing code.
- Explicitly cover:
  - **Trade-offs** (simplicity vs flexibility, consistency vs latency, ops cost).
  - **Reversibility** (Easy / Moderate / Expensive).
  - **Under-the-hood mechanics** (e.g., how indexes, proxies, or transactions
    actually execute).
- Update the **Live Top-Down Progress Tree** as decisions are explicitly
  confirmed.

### Step 3 — Draft & Refine the ADR
- For any non-trivial architectural decision, capture an ADR (Architecture
  Decision Record). Prefer having the user draft it first (or write a `Proposed`
  draft if the user asks) and refine it together before marking it `Accepted`.
- Standard ADR sections:
  - Header: `Status`, `Date`, `Reversibility` (`Easy` | `Moderate` | `Expensive`)
  - `Context` — problem and constraints
  - `Decision` — what we chose and why
  - `Alternatives considered` — what we rejected and why
  - `Consequences & Trade-offs` — what gets easier, harder, or riskier
  - `What would make us revisit this?` — concrete trigger to change course

### Step 4 — User Specifies the Test Matrix & Failure Modes
- Before any code is written, have the **user** propose what behaviors,
  invariants, edge cases, and failure modes must be tested; then pressure-test
  the list and flag any missing cases.
- **Do not** hand the user pre-designed `TODO` boilerplate to fill in. If the
  user wants to write a specific high-learning slice firsthand (e.g., a PostGIS
  SQL query or core algorithm), offer it as optional—otherwise let the user
  focus on directing and reviewing.

### Step 5 — AI Implements Strictly to Spec
- Implement the production code and tests strictly matching the agreed
  mini-spec, ADR, and user-defined test matrix.
- Do not introduce unapproved abstractions or silent dependencies.

### Step 6 — Active Diff Review & "What Breaks If..." Check
- Walk through the diff together against the original mini-spec, test matrix,
  and ADR.
- Run tests and inspect concrete evidence (query plans, logs, traces).
- Stress-test understanding with 2–3 failure scenarios (*"What happens if two
  requests hit this concurrently? What if upstream times out?"*).
- Update the progress tree to reflect the completed chunk before moving on.

---

## Live Top-Down Progress Tree Diagram

After scoping a phase or chunk (Step 1), render a visual tree diagram and update
it at key milestones (when decisions lock in, an ADR is drafted/accepted, or a
step completes).

### Visual Rules
- **True top-down tree layout:** Root phase/goal at the top, branching downward
  with orthogonal parent-child SVG connectors (`<svg>`) into chunks, pillars,
  and concrete leaf items (do **not** use a flat vertical bullet list).
- **Render inline:** Validate with `html_preview` (inspect the rendered PNG for
  alignment, contrast, and text overflow), then display with `html_render`
  (leaving `html`/`body` background transparent and using theme CSS variables:
  `--card`, `--secondary`, `--foreground`, `--muted-foreground`, `--border`,
  `--success`, `--warning`, `--warning-surface`, `--font-sans`, `--font-mono`).
- **Clear visual status legend:**
  - **Green (`--success`):** Decided / Done *(only after explicit user confirmation)*.
  - **Amber (`--warning`):** Currently open / Reviewing ("You are here").
  - **Dashed muted (`--muted-foreground`):** Up next / Later chunks.
- **No restating:** After calling `html_render`, do not describe the diagram in
  text—just state the next step or open question concisely.
