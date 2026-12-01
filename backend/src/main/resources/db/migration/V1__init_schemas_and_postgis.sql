-- Hands-on slice (Phase 0b):
-- 1. Enable the PostGIS extension (CREATE EXTENSION IF NOT EXISTS ...)
CREATE EXTENSION IF NOT EXISTS postgis;
-- 2. Create the 5 module schemas: catalog, ingest, trips, auth, notifications
CREATE SCHEMA catalog;
CREATE SCHEMA ingest;
CREATE SCHEMA trips;
CREATE SCHEMA auth;
CREATE SCHEMA notifications;