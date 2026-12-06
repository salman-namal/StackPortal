ALTER TABLE supplier_store
  ADD COLUMN code VARCHAR(32),
  ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
  ADD COLUMN owner_name VARCHAR(120) NOT NULL DEFAULT '',
  ADD COLUMN whatsapp VARCHAR(40) NOT NULL DEFAULT '',
  ADD COLUMN alternate_phone VARCHAR(40) NOT NULL DEFAULT '',
  ADD COLUMN email VARCHAR(254) NOT NULL DEFAULT '',
  ADD COLUMN area_market VARCHAR(120) NOT NULL DEFAULT '',
  ADD COLUMN province VARCHAR(100) NOT NULL DEFAULT '',
  ADD COLUMN map_link VARCHAR(500) NOT NULL DEFAULT '',
  ADD COLUMN ntn VARCHAR(40) NOT NULL DEFAULT '',
  ADD COLUMN strn VARCHAR(40) NOT NULL DEFAULT '',
  ADD COLUMN notes VARCHAR(1000) NOT NULL DEFAULT '',
  ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now();

UPDATE supplier_store SET code = 'SUP-' || lpad(id::text, 6, '0') WHERE code IS NULL;
ALTER TABLE supplier_store ALTER COLUMN code SET NOT NULL;
CREATE UNIQUE INDEX supplier_store_code_unique ON supplier_store(code);
CREATE INDEX supplier_store_active_name_idx ON supplier_store(active, lower(name));

CREATE FUNCTION assign_supplier_store_code() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.code IS NULL OR btrim(NEW.code) = '' THEN
    NEW.code := 'SUP-' || lpad(NEW.id::text, 6, '0');
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END $$;
CREATE TRIGGER supplier_store_code_before_insert
  BEFORE INSERT ON supplier_store FOR EACH ROW EXECUTE FUNCTION assign_supplier_store_code();
CREATE TRIGGER supplier_store_updated_before_update
  BEFORE UPDATE ON supplier_store FOR EACH ROW EXECUTE FUNCTION assign_supplier_store_code();
