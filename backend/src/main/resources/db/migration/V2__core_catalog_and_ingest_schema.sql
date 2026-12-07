-- =============================================================================
-- Core catalog & ingest schema + PostGIS spatial model (Phase 1a)
-- =============================================================================
-- * Every table is explicitly schema-qualified (catalog.* or ingest.*).
-- * Zero cross-schema foreign keys so modules can split cleanly in Phase 5.
-- * All timestamps use TIMESTAMPTZ (UTC-safe).
-- * PostGIS ST_MakePoint argument order is (lng, lat) — X then Y.
-- =============================================================================

-- 1. catalog.competitions
CREATE TABLE catalog.competitions (
    slug          TEXT PRIMARY KEY,
    name          TEXT NOT NULL,
    short_name    TEXT NOT NULL,
    group_key     TEXT NOT NULL,
    featured      BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order    INTEGER NOT NULL,
    tbc_weeks     INTEGER NOT NULL,
    tbc_text      TEXT NOT NULL,
    tbc_tv        BOOLEAN NOT NULL DEFAULT FALSE,
    active        BOOLEAN NOT NULL DEFAULT TRUE,
    espn_logo_url TEXT,
    crest_key     TEXT
);

-- 2. catalog.teams
CREATE TABLE catalog.teams (
    espn_id        TEXT PRIMARY KEY,
    name           TEXT NOT NULL,
    short_name     TEXT NOT NULL,
    abbreviation   TEXT,
    espn_logo_url  TEXT,
    crest_key      TEXT,
    crest_attempts INTEGER NOT NULL DEFAULT 0,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 3. catalog.venues
CREATE TABLE catalog.venues (
    venue_key        TEXT PRIMARY KEY,
    name             TEXT NOT NULL,
    city             TEXT,
    country          TEXT,
    lat              DOUBLE PRECISION,
    lng              DOUBLE PRECISION,
    location         geography(Point, 4326) GENERATED ALWAYS AS (
        CASE
            WHEN lat IS NOT NULL AND lng IS NOT NULL
            THEN ST_SetSRID(ST_MakePoint(lng, lat), 4326)::geography
        END
    ) STORED,
    precision        TEXT CHECK (precision IN ('stadium', 'city')),
    source           TEXT CHECK (source IN ('photon', 'override')),
    geocode_attempts INTEGER NOT NULL DEFAULT 0,
    last_geocoded_at TIMESTAMPTZ,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_venues_coords_pair CHECK ((lat IS NULL) = (lng IS NULL)),
    CONSTRAINT chk_venues_lat_range   CHECK (lat IS NULL OR lat BETWEEN -90 AND 90),
    CONSTRAINT chk_venues_lng_range   CHECK (lng IS NULL OR lng BETWEEN -180 AND 180)
);

CREATE INDEX idx_venues_location ON catalog.venues USING GIST (location);

-- 4. catalog.venue_overrides
-- Intentionally has no FK to catalog.venues so overrides can be seeded before
-- venues are discovered and geocoded by ingestion.
CREATE TABLE catalog.venue_overrides (
    venue_key TEXT PRIMARY KEY,
    lat       DOUBLE PRECISION NOT NULL CHECK (lat BETWEEN -90 AND 90),
    lng       DOUBLE PRECISION NOT NULL CHECK (lng BETWEEN -180 AND 180),
    precision TEXT NOT NULL CHECK (precision IN ('stadium', 'city')),
    note      TEXT
);

-- 5. catalog.fixtures
CREATE TABLE catalog.fixtures (
    espn_id          TEXT PRIMARY KEY,
    competition_slug TEXT NOT NULL REFERENCES catalog.competitions(slug),
    home_team_id     TEXT NOT NULL REFERENCES catalog.teams(espn_id),
    away_team_id     TEXT NOT NULL REFERENCES catalog.teams(espn_id),
    venue_key        TEXT REFERENCES catalog.venues(venue_key),
    kickoff_at       TIMESTAMPTZ NOT NULL,
    time_valid       BOOLEAN NOT NULL DEFAULT TRUE,
    neutral_site     BOOLEAN NOT NULL DEFAULT FALSE,
    status_state     TEXT NOT NULL CHECK (status_state IN ('pre', 'in', 'post')),
    status_name      TEXT NOT NULL,
    status_detail    TEXT,
    home_score       INTEGER,
    away_score       INTEGER,
    espn_url         TEXT,
    last_seen_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_fixtures_kickoff_at          ON catalog.fixtures (kickoff_at);
CREATE INDEX idx_fixtures_competition_kickoff ON catalog.fixtures (competition_slug, kickoff_at);
CREATE INDEX idx_fixtures_venue_key           ON catalog.fixtures (venue_key);

-- 6. catalog.fixture_changes
CREATE TABLE catalog.fixture_changes (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    fixture_espn_id TEXT NOT NULL REFERENCES catalog.fixtures(espn_id) ON DELETE CASCADE,
    change_type     TEXT NOT NULL,
    old_value       TEXT,
    new_value       TEXT,
    detected_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_fixture_changes_fixture_detected
    ON catalog.fixture_changes (fixture_espn_id, detected_at DESC);

-- 7. ingest.ingest_queue
-- Intentionally has no FK to catalog.competitions(slug) to preserve module DB isolation.
CREATE TABLE ingest.ingest_queue (
    competition_slug   TEXT NOT NULL,
    year_month         TEXT NOT NULL CHECK (year_month ~ '^\d{4}-(0[1-9]|1[0-2])$'),
    next_due_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_fetched_at    TIMESTAMPTZ,
    last_status        TEXT CHECK (last_status IN ('ok', 'error')),
    consecutive_errors INTEGER NOT NULL DEFAULT 0,
    last_error         TEXT,
    PRIMARY KEY (competition_slug, year_month)
);

CREATE INDEX idx_ingest_queue_next_due ON ingest.ingest_queue (next_due_at);

-- 8. ingest.ingest_runs
CREATE TABLE ingest.ingest_runs (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run_type          TEXT NOT NULL CHECK (run_type IN ('sweep', 'live_refresh')),
    target            TEXT,
    started_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at       TIMESTAMPTZ,
    status            TEXT NOT NULL CHECK (status IN ('running', 'ok', 'error')),
    fixtures_upserted INTEGER NOT NULL DEFAULT 0,
    changes_detected  INTEGER NOT NULL DEFAULT 0,
    venues_geocoded   INTEGER NOT NULL DEFAULT 0,
    crests_copied     INTEGER NOT NULL DEFAULT 0,
    error_message     TEXT
);

CREATE INDEX idx_ingest_runs_started_at ON ingest.ingest_runs (started_at DESC);
