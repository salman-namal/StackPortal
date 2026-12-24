ALTER TABLE supplier_store ALTER COLUMN phone DROP NOT NULL;

UPDATE supplier_store
SET phone = NULL
WHERE btrim(phone) = '';

CREATE FUNCTION supplier_store_phone_key(value TEXT) RETURNS TEXT
LANGUAGE sql
IMMUTABLE
AS $$
  SELECT CASE
    WHEN digits = '' THEN NULL
    WHEN digits ~ '^0[0-9]{10}$' THEN '92' || substr(digits, 2)
    ELSE digits
  END
  FROM (SELECT regexp_replace(coalesce(value, ''), '[^0-9]', '', 'g') AS digits) normalized
$$;

DO $$
DECLARE duplicate_phones TEXT;
BEGIN
  SELECT string_agg(phone_key || ' (' || stores || ')', '; ' ORDER BY phone_key)
    INTO duplicate_phones
  FROM (
    SELECT supplier_store_phone_key(phone) AS phone_key,
           string_agg(name, ', ' ORDER BY name) AS stores
    FROM supplier_store
    GROUP BY supplier_store_phone_key(phone)
    HAVING supplier_store_phone_key(phone) IS NOT NULL AND count(*) > 1
  ) duplicates;

  IF duplicate_phones IS NOT NULL THEN
    RAISE EXCEPTION 'Cannot enforce unique supplier primary phones; duplicate normalized numbers: %', duplicate_phones;
  END IF;
END $$;

CREATE UNIQUE INDEX supplier_store_phone_key_unique
  ON supplier_store(supplier_store_phone_key(phone));
