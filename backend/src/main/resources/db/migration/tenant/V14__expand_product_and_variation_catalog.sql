ALTER TABLE product
  ADD COLUMN IF NOT EXISTS short_name VARCHAR(100),
  ADD COLUMN IF NOT EXISTS description VARCHAR(1000) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS photos JSONB NOT NULL DEFAULT '[]'::jsonb;

UPDATE product SET short_name = name WHERE short_name IS NULL OR btrim(short_name) = '';
ALTER TABLE product ALTER COLUMN short_name SET NOT NULL;

ALTER TABLE product_variant
  ADD COLUMN IF NOT EXISTS unit_id BIGINT REFERENCES unit,
  ADD COLUMN IF NOT EXISTS sale_price NUMERIC(14,2) CHECK (sale_price IS NULL OR sale_price >= 0);

UPDATE product_variant SET unit_id = (SELECT id FROM unit WHERE is_default) WHERE unit_id IS NULL;
ALTER TABLE product_variant ALTER COLUMN unit_id SET NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS product_active_brand_model_unique
  ON product (lower(btrim(brand)), lower(btrim(model))) WHERE active;
CREATE UNIQUE INDEX IF NOT EXISTS product_active_name_unique
  ON product (lower(btrim(name)))
  WHERE active AND (btrim(brand) = '' OR btrim(model) = '');
CREATE UNIQUE INDEX IF NOT EXISTS product_variant_active_dimensions_unique
  ON product_variant (product_id, lower(coalesce(attributes->>'color','')),
    lower(coalesce(attributes->>'sizeCapacity','')), unit_id) WHERE active;
