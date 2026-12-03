-- Turn on PostGIS when the server ships it (the docker-compose postgis/postgis image does).
-- Plain PostgreSQL (for example the embedded test database) skips this, and
-- ClusteringService then falls back to clustering in Java.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'postgis') THEN
        CREATE EXTENSION IF NOT EXISTS postgis;
    END IF;
END
$$;
