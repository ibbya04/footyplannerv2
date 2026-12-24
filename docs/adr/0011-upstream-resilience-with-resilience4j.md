# 0011. Upstream HTTP Resilience with Resilience4j

- **Status:** Accepted
- **Date:** 2026-12-24
- **Reversibility:** Moderate (policy numbers and decorator wiring are Easy; the `UpstreamUnavailableException` contract in `ingest.domain` is Moderate once the scheduler in 1c.2 catches it)

## Context

The `ingest` module calls three external HTTP upstreams with very different traffic patterns, failure profiles, and business urgency:

1. **ESPN Scoreboard (`espn`)** — High urgency; bursts during 26-league sweeps and live matchday refreshes. Occasional transient `5xx` blips or `429` throttling, plus rare non-retryable `4xx`/parse errors. Needs moderate throughput and shorter cooldowns.
2. **Photon Geocoder (`photon`)** — Low urgency (eventually consistent); free community OSM service that is very sensitive to bursts and can make up to 2 HTTP calls per venue (stadium + city fallback). Needs a strict rate limit (~1 req/sec) and longer open-circuit cooldowns.
3. **ESPN Crest CDN (`crests`)** — Low urgency (mostly one-time copies into MinIO/S3, retried on later runs); separate host from the scoreboard API, with frequent per-URL `404`s or invalid payloads that represent bad item data rather than a CDN outage.

Without resilience policies, a single upstream outage or `429` storm causes sequential sweeps and enrichment batches to hang through repeated timeouts, hammer struggling servers, or fail to isolate one broken upstream from the others. At the same time, per ADRs 0003 and 0005, `ingest.domain` and `ingest.application` must remain decoupled from Resilience4j library types.

## Decision

1. **Programmatic `Decorators` via a package-private helper (`UpstreamResilience`) + `Upstream` enum** inside `ingest.infrastructure`, backed by `resilience4j-spring-boot3` registries configured in `application.yml`.
   - Keeps each HTTP client's `query`/`download` method concise and readable while sharing one consistent policy shape across all three clients.
   - Using an `Upstream` enum (`ESPN`, `PHOTON`, `CRESTS`) prevents silent typos in registry lookups.
2. **Fixed nesting order (outermost → innermost): `Retry → CircuitBreaker → RateLimiter → HTTP`.**
   - `RateLimiter` sits innermost so **every** outbound HTTP attempt (initial call and every retry) acquires a permit and retries can never burst past our rate cap.
   - `Retry` wraps `CircuitBreaker` so every raw upstream failure is recorded by the breaker (tripping fast during real outages), and if the circuit opens mid-retry, `Retry` stops immediately because `CallNotPermittedException` is not retried.
3. **Strict error classification and boundary exception translation:**
   - Both `Retry` and `CircuitBreaker` react **only** to retryable upstream failures (`UpstreamClientException::isRetryable` and `CrestDownloadException::isRetryable`). Item-level non-retryable errors (`404`, `403`, malformed JSON, bad MIME/size) never retry and never trip a circuit breaker.
   - `UpstreamResilience` catches Resilience4j's `CallNotPermittedException` (circuit `OPEN`) and `RequestNotPermitted` (rate-limit timeout) and translates them into a new `UpstreamUnavailableException` in `ingest.domain`. Neither `ingest.domain` nor `ingest.application` imports `io.github.resilience4j.*`, and `catalog` never sees these exceptions at all.
4. **Per-upstream YAML profiles & non-failing Actuator health:**
   - Independent `espn`, `photon`, and `crests` configurations in `application.yml` (exponential backoff with jitter via `enableExponentialBackoff` + `exponentialRandomizationFactor`).
   - Expose circuit breaker state under `/actuator/health` with `registerHealthIndicator: true` and `allowHealthIndicatorToFail: false`, so breaker state is visible without marking the whole application `DOWN` when a non-critical upstream (like Photon) is open.

## Alternatives considered

- **Declarative Spring AOP annotations (`@Retry`, `@CircuitBreaker`, `@RateLimiter`):** Rejected because internal self-invocation (`PhotonGeocoderClient.geocode()` calling `this.query()` twice) bypasses Spring proxies, execution order is hidden in numeric `aspect-order` properties rather than visible in code, and testing policies requires booting Spring AOP proxies.
- **`CircuitBreaker` outside `Retry` (`CircuitBreaker → Retry → RateLimiter`):** Rejected because during a real outage every call burns all 3 retries and backoff sleeps just to record a single failure on the breaker, delaying fail-fast protection.
- **Reusing `UpstreamClientException` / `CrestDownloadException` instead of `UpstreamUnavailableException`:** Rejected because the Slice 1c.2 scheduler needs to distinguish an individual item failure from an open circuit / rate-limit block so it can pause a sweep early without incrementing `consecutive_errors` on remaining queued items.

## Consequences & Trade-offs

- **Easier:** Fast fail on upstream outages, polite per-upstream rate limiting, zero AOP proxy surprises, fast plain JUnit testing with in-memory registries, and clean scheduler short-circuiting in Slice 1c.2.
- **Harder / Trade-offs:**
  - All three clients share one uniform decorator shape (`Retry → CircuitBreaker → RateLimiter`); if a future upstream needs a different composition (e.g., no retry or a `Bulkhead`), `UpstreamResilience` will need an overload or per-client wiring.
  - Because `Retry` sits outside `CircuitBreaker`, a transient blip that fails twice before succeeding on attempt 3 still records 2 failures + 1 success in the breaker's sliding window.
- **Boundary safety:** `ingest.domain`, `ingest.application`, and `catalog` stay completely free of Resilience4j dependencies (enforced by ArchUnit).

## What would make us revisit this?

- Running multiple backend replicas where in-memory Resilience4j rate limiters are no longer sufficient and a distributed limiter (e.g., Redis) is required (planned for Phase 5).
- Introducing an upstream with a fundamentally different resilience shape (e.g., async calls needing `TimeLimiter` or concurrency caps needing `Bulkhead`).
- Observing false-positive circuit trips on transient ESPN blips in Phase 2 observability dashboards, which would justify tuning sliding-window thresholds or revisiting `CircuitBreaker`-outside-`Retry`.
