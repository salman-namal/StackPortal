CREATE TABLE IF NOT EXISTS unit (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    short_code VARCHAR(20) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS unit_name_case_insensitive_unique ON unit (lower(name));
CREATE UNIQUE INDEX IF NOT EXISTS unit_short_code_case_insensitive_unique ON unit (lower(short_code));
CREATE UNIQUE INDEX IF NOT EXISTS unit_single_default_unique ON unit (is_default) WHERE is_default;

INSERT INTO unit(name, short_code, is_default)
VALUES ('Piece', 'pcs', TRUE)
ON CONFLICT (lower(name)) DO NOTHING;

UPDATE unit
SET is_default = TRUE
WHERE lower(name) = 'piece' AND NOT EXISTS (SELECT 1 FROM unit WHERE is_default);

CREATE OR REPLACE FUNCTION assign_unit_short_code() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.short_code IS NULL OR btrim(NEW.short_code) = '' THEN
    NEW.short_code := 'UNT-' || lpad(NEW.id::text, 6, '0');
  END IF;
  RETURN NEW;
END $$;
DROP TRIGGER IF EXISTS unit_short_code_before_insert ON unit;
CREATE TRIGGER unit_short_code_before_insert BEFORE INSERT ON unit FOR EACH ROW EXECUTE FUNCTION assign_unit_short_code();
