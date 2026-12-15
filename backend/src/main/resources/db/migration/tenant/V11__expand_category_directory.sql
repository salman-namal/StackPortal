ALTER TABLE category
  ADD COLUMN IF NOT EXISTS code VARCHAR(32),
  ADD COLUMN IF NOT EXISTS description VARCHAR(1000) NOT NULL DEFAULT '';

UPDATE category SET code = 'CAT-' || lpad(id::text, 6, '0') WHERE code IS NULL;
ALTER TABLE category ALTER COLUMN code SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS category_code_unique ON category(code);

ALTER TABLE category ALTER COLUMN tracking_mode SET DEFAULT 'QUANTITY';

CREATE OR REPLACE FUNCTION assign_category_code() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.code IS NULL OR btrim(NEW.code) = '' THEN
    NEW.code := 'CAT-' || lpad(NEW.id::text, 6, '0');
  END IF;
  RETURN NEW;
END $$;
DROP TRIGGER IF EXISTS category_code_before_insert ON category;
CREATE TRIGGER category_code_before_insert BEFORE INSERT ON category FOR EACH ROW EXECUTE FUNCTION assign_category_code();
