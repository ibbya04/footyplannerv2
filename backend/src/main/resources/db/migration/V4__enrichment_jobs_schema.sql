-- =============================================================================
-- Enrichment jobs schema updates (Phase 1b.3 — ADRs 0008 & 0009)
-- =============================================================================
-- * Add crest_attempts to catalog.competitions to match catalog.teams.
-- * Expand ingest.ingest_runs.run_type to record decoupled 'geocode' and
--   'crest_sync' runs alongside 'sweep' and 'live_refresh'.
-- =============================================================================

ALTER TABLE catalog.competitions
    ADD COLUMN crest_attempts INTEGER NOT NULL DEFAULT 0;

ALTER TABLE ingest.ingest_runs
    DROP CONSTRAINT ingest_runs_run_type_check;

ALTER TABLE ingest.ingest_runs
    ADD CONSTRAINT ingest_runs_run_type_check
        CHECK (run_type IN ('sweep', 'live_refresh', 'geocode', 'crest_sync'));
