-- Spatial index for the PostGIS clustering query, only when PostGIS is installed.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'postgis') THEN
        EXECUTE 'CREATE INDEX IF NOT EXISTS idx_complaints_location ON complaints '
             || 'USING GIST (ST_SetSRID(ST_MakePoint(longitude, latitude), 4326))';
    END IF;
END
$$;
